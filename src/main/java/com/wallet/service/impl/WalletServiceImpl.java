package com.wallet.service.impl;

import com.wallet.dto.BalanceResponse;
import com.wallet.dto.CreateWalletRequest;
import com.wallet.dto.TransactionRequest;
import com.wallet.dto.TransactionResponse;
import com.wallet.dto.WalletResponse;
import com.wallet.entity.Transaction;
import com.wallet.entity.TransactionType;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.exception.DuplicateTransactionException;
import com.wallet.exception.InsufficientFundsException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletAlreadyExistsException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.repository.TransactionRepository;
import com.wallet.repository.WalletRepository;
import com.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WalletServiceImpl implements WalletService {

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;

    // -------------------------------------------------------------------------
    // Write operations — READ_COMMITTED + pessimistic FOR UPDATE row lock
    // Isolation.READ_COMMITTED is PostgreSQL's default; the FOR UPDATE lock
    // on the wallet row is what serialises concurrent deposit/withdraw calls.
    // -------------------------------------------------------------------------

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WalletResponse createWallet(CreateWalletRequest request) {
        if (walletRepository.existsByOwnerId(request.ownerId())) {
            throw new WalletAlreadyExistsException(
                    "Wallet already exists for owner: " + request.ownerId());
        }
        Wallet wallet = Wallet.builder()
                .ownerId(request.ownerId())
                .balance(BigDecimal.ZERO)
                .currency(request.currency())
                .build();
        return toWalletResponse(walletRepository.save(wallet));
    }

    /**
     * Deposit flow:
     * 1. Lock wallet row (SELECT … FOR UPDATE) — blocks concurrent writes on same wallet
     * 2. Validate wallet is ACTIVE
     * 3. Idempotency check on referenceId (if provided)
     * 4. Add amount, persist wallet + transaction atomically
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse deposit(String walletId, TransactionRequest request) {
        validateAmount(request.amount());

        Wallet wallet = lockedWallet(walletId);
        assertWalletActive(wallet);
        checkIdempotency(walletId, request.referenceId());

        BigDecimal newBalance = wallet.getBalance().add(request.amount());
        wallet.setBalance(newBalance);

        Transaction tx = buildTransaction(wallet, TransactionType.DEPOSIT, request, newBalance);
        walletRepository.save(wallet);
        transactionRepository.save(tx);

        log.info("DEPOSIT walletId={} amount={} newBalance={}", walletId, request.amount(), newBalance);
        return toTransactionResponse(tx);
    }

    /**
     * Withdraw flow:
     * 1. Lock wallet row (SELECT … FOR UPDATE)
     * 2. Validate wallet is ACTIVE
     * 3. Idempotency check on referenceId (if provided)
     * 4. Verify sufficient balance
     * 5. Subtract amount, persist wallet + transaction atomically
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse withdraw(String walletId, TransactionRequest request) {
        validateAmount(request.amount());

        Wallet wallet = lockedWallet(walletId);
        assertWalletActive(wallet);
        checkIdempotency(walletId, request.referenceId());

        if (wallet.getBalance().compareTo(request.amount()) < 0) {
            throw new InsufficientFundsException(
                    "Insufficient funds. Available: " + wallet.getBalance()
                    + " " + wallet.getCurrency() + ", requested: " + request.amount());
        }

        BigDecimal newBalance = wallet.getBalance().subtract(request.amount());
        wallet.setBalance(newBalance);

        Transaction tx = buildTransaction(wallet, TransactionType.WITHDRAW, request, newBalance);
        walletRepository.save(wallet);
        transactionRepository.save(tx);

        log.info("WITHDRAW walletId={} amount={} newBalance={}", walletId, request.amount(), newBalance);
        return toTransactionResponse(tx);
    }

    // -------------------------------------------------------------------------
    // Read operations — readOnly = true (no lock needed, consistent snapshot)
    // -------------------------------------------------------------------------

    @Override
    public BalanceResponse getBalance(String walletId) {
        Wallet wallet = findWalletById(walletId);
        return new BalanceResponse(wallet.getId(), wallet.getBalance(), wallet.getCurrency());
    }

    @Override
    public WalletResponse getWalletById(String id) {
        return toWalletResponse(findWalletById(id));
    }

    @Override
    public WalletResponse getWalletByOwnerId(String ownerId) {
        return walletRepository.findByOwnerId(ownerId)
                .map(this::toWalletResponse)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Wallet not found for owner: " + ownerId));
    }

    @Override
    public Page<TransactionResponse> getTransactions(String walletId, Pageable pageable) {
        if (!walletRepository.existsById(walletId)) {
            throw new ResourceNotFoundException("Wallet not found: " + walletId);
        }
        return transactionRepository.findByWalletId(walletId, pageable)
                .map(this::toTransactionResponse);
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * Fetches the wallet with a PESSIMISTIC_WRITE (SELECT … FOR UPDATE) lock.
     * All concurrent threads targeting the same walletId will queue at the DB level.
     */
    private Wallet lockedWallet(String walletId) {
        return walletRepository.findByIdWithLock(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));
    }

    private Wallet findWalletById(String id) {
        return walletRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + id));
    }

    private void validateAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }
    }

    private void assertWalletActive(Wallet wallet) {
        if (wallet.getStatus() != WalletStatus.ACTIVE) {
            throw new WalletNotActiveException(
                    "Wallet " + wallet.getId() + " is " + wallet.getStatus()
                    + ". Only ACTIVE wallets can process transactions.");
        }
    }

    /**
     * Prevents duplicate processing when the caller supplies a referenceId.
     * The unique partial index on (wallet_id, reference_id) in the DB is the
     * ultimate guard; this check provides a fast, readable early rejection.
     */
    private void checkIdempotency(String walletId, String referenceId) {
        if (referenceId != null && !referenceId.isBlank()
                && transactionRepository.existsByWalletIdAndReferenceId(walletId, referenceId)) {
            throw new DuplicateTransactionException(
                    "Transaction with referenceId '" + referenceId + "' already processed.");
        }
    }

    private Transaction buildTransaction(Wallet wallet, TransactionType type,
                                         TransactionRequest request, BigDecimal balanceAfter) {
        return Transaction.builder()
                .wallet(wallet)
                .type(type)
                .amount(request.amount())
                .balanceAfter(balanceAfter)
                .description(request.description())
                .referenceId(request.referenceId())
                .build();
    }

    private WalletResponse toWalletResponse(Wallet w) {
        return new WalletResponse(
                w.getId(), w.getOwnerId(), w.getBalance(),
                w.getCurrency(), w.getStatus(), w.getCreatedAt(), w.getUpdatedAt());
    }

    private TransactionResponse toTransactionResponse(Transaction t) {
        return new TransactionResponse(
                t.getId(), t.getWallet().getId(), t.getType(),
                t.getAmount(), t.getBalanceAfter(), t.getWallet().getCurrency(),
                t.getDescription(), t.getReferenceId(), t.getCreatedAt());
    }
}
