package com.wallet.service;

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
import com.wallet.service.impl.WalletServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
@DisplayName("WalletService Unit Tests")
class WalletServiceTest {

    @Mock WalletRepository walletRepository;
    @Mock TransactionRepository transactionRepository;
    @InjectMocks WalletServiceImpl service;

    private UUID walletId;
    private Wallet activeWallet;

    @BeforeEach
    void setUp() {
        walletId = UUID.randomUUID();
        activeWallet = wallet(walletId, new BigDecimal("500.00"), WalletStatus.ACTIVE);
    }

    // ─────────────────────────────────────────────
    // createWallet
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("createWallet")
    class CreateWallet {

        @Test
        @DisplayName("creates wallet with zero balance when owner has no existing wallet")
        void success() {
            UUID ownerId = UUID.randomUUID();
            CreateWalletRequest req = new CreateWalletRequest(ownerId, "USD");
            Wallet saved = wallet(UUID.randomUUID(), BigDecimal.ZERO, WalletStatus.ACTIVE);
            saved.setOwnerId(ownerId);
            saved.setCurrency("USD");

            given(walletRepository.existsByOwnerId(ownerId)).willReturn(false);
            given(walletRepository.save(any())).willReturn(saved);

            WalletResponse response = service.createWallet(req);

            assertThat(response.balance()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(response.currency()).isEqualTo("USD");
            assertThat(response.status()).isEqualTo(WalletStatus.ACTIVE);
        }

        @Test
        @DisplayName("throws WalletAlreadyExistsException when owner already has a wallet")
        void duplicateOwner() {
            UUID ownerId = UUID.randomUUID();
            given(walletRepository.existsByOwnerId(ownerId)).willReturn(true);

            assertThatThrownBy(() -> service.createWallet(new CreateWalletRequest(ownerId, "USD")))
                    .isInstanceOf(WalletAlreadyExistsException.class)
                    .hasMessageContaining(ownerId.toString());

            then(walletRepository).should(never()).save(any());
        }
    }

    // ─────────────────────────────────────────────
    // deposit
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("deposit")
    class Deposit {

        @Test
        @DisplayName("adds amount to balance and records DEPOSIT transaction")
        void success() {
            TransactionRequest req = txRequest("200.00", null);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(walletRepository.save(any())).willReturn(activeWallet);
            given(transactionRepository.save(any())).willAnswer(inv -> stubTx(inv.getArgument(0)));

            TransactionResponse response = service.deposit(walletId, req);

            assertThat(response.type()).isEqualTo(TransactionType.DEPOSIT);
            assertThat(response.amount()).isEqualByComparingTo("200.00");
            assertThat(response.balanceAfter()).isEqualByComparingTo("700.00");
        }

        @Test
        @DisplayName("throws ResourceNotFoundException when wallet does not exist")
        void walletNotFound() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.empty());

            assertThatThrownBy(() -> service.deposit(walletId, txRequest("100.00", null)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("throws WalletNotActiveException when wallet is SUSPENDED")
        void walletSuspended() {
            activeWallet.setStatus(WalletStatus.SUSPENDED);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));

            assertThatThrownBy(() -> service.deposit(walletId, txRequest("100.00", null)))
                    .isInstanceOf(WalletNotActiveException.class)
                    .hasMessageContaining("SUSPENDED");
        }

        @Test
        @DisplayName("throws WalletNotActiveException when wallet is CLOSED")
        void walletClosed() {
            activeWallet.setStatus(WalletStatus.CLOSED);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));

            assertThatThrownBy(() -> service.deposit(walletId, txRequest("100.00", null)))
                    .isInstanceOf(WalletNotActiveException.class)
                    .hasMessageContaining("CLOSED");
        }

        @Test
        @DisplayName("throws DuplicateTransactionException when referenceId already used")
        void duplicateReferenceId() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(transactionRepository.existsByWalletIdAndReferenceId(walletId, "ref-001")).willReturn(true);

            assertThatThrownBy(() -> service.deposit(walletId, txRequest("100.00", "ref-001")))
                    .isInstanceOf(DuplicateTransactionException.class)
                    .hasMessageContaining("ref-001");
        }

        @Test
        @DisplayName("throws IllegalArgumentException for zero amount")
        void zeroAmount() {
            assertThatThrownBy(() -> service.deposit(walletId, txRequest("0", null)))
                    .isInstanceOf(IllegalArgumentException.class);
            then(walletRepository).should(never()).findByIdWithLock(any());
        }

        @Test
        @DisplayName("throws IllegalArgumentException for negative amount")
        void negativeAmount() {
            assertThatThrownBy(() -> service.deposit(walletId, txRequest("-50.00", null)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("skips idempotency check when referenceId is null")
        void nullReferenceIdSkipsIdempotencyCheck() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(walletRepository.save(any())).willReturn(activeWallet);
            given(transactionRepository.save(any())).willAnswer(inv -> stubTx(inv.getArgument(0)));

            service.deposit(walletId, txRequest("100.00", null));

            then(transactionRepository).should(never()).existsByWalletIdAndReferenceId(any(), any());
        }

        @Test
        @DisplayName("skips idempotency check when referenceId is blank")
        void blankReferenceIdSkipsIdempotencyCheck() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(walletRepository.save(any())).willReturn(activeWallet);
            given(transactionRepository.save(any())).willAnswer(inv -> stubTx(inv.getArgument(0)));

            service.deposit(walletId, txRequest("100.00", "   "));

            then(transactionRepository).should(never()).existsByWalletIdAndReferenceId(any(), any());
        }
    }

    // ─────────────────────────────────────────────
    // withdraw
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("withdraw")
    class Withdraw {

        @Test
        @DisplayName("subtracts amount from balance and records WITHDRAW transaction")
        void success() {
            TransactionRequest req = txRequest("200.00", null);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(walletRepository.save(any())).willReturn(activeWallet);
            given(transactionRepository.save(any())).willAnswer(inv -> stubTx(inv.getArgument(0)));

            TransactionResponse response = service.withdraw(walletId, req);

            assertThat(response.type()).isEqualTo(TransactionType.WITHDRAW);
            assertThat(response.balanceAfter()).isEqualByComparingTo("300.00");
        }

        @Test
        @DisplayName("allows withdrawal of exact balance (boundary)")
        void exactBalance() {
            TransactionRequest req = txRequest("500.00", null);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(walletRepository.save(any())).willReturn(activeWallet);
            given(transactionRepository.save(any())).willAnswer(inv -> stubTx(inv.getArgument(0)));

            TransactionResponse response = service.withdraw(walletId, req);

            assertThat(response.balanceAfter()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("throws InsufficientFundsException when amount exceeds balance")
        void insufficientFunds() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));

            assertThatThrownBy(() -> service.withdraw(walletId, txRequest("500.01", null)))
                    .isInstanceOf(InsufficientFundsException.class)
                    .hasMessageContaining("500.00");

            then(transactionRepository).should(never()).save(any());
        }

        @Test
        @DisplayName("throws InsufficientFundsException when balance is zero")
        void zeroBalance() {
            activeWallet.setBalance(BigDecimal.ZERO);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));

            assertThatThrownBy(() -> service.withdraw(walletId, txRequest("0.01", null)))
                    .isInstanceOf(InsufficientFundsException.class);
        }

        @Test
        @DisplayName("throws ResourceNotFoundException when wallet does not exist")
        void walletNotFound() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.empty());

            assertThatThrownBy(() -> service.withdraw(walletId, txRequest("100.00", null)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("throws WalletNotActiveException when wallet is SUSPENDED")
        void walletSuspended() {
            activeWallet.setStatus(WalletStatus.SUSPENDED);
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));

            assertThatThrownBy(() -> service.withdraw(walletId, txRequest("100.00", null)))
                    .isInstanceOf(WalletNotActiveException.class);
        }

        @Test
        @DisplayName("throws DuplicateTransactionException for repeated referenceId")
        void duplicateReferenceId() {
            given(walletRepository.findByIdWithLock(walletId)).willReturn(Optional.of(activeWallet));
            given(transactionRepository.existsByWalletIdAndReferenceId(walletId, "ref-dup")).willReturn(true);

            assertThatThrownBy(() -> service.withdraw(walletId, txRequest("100.00", "ref-dup")))
                    .isInstanceOf(DuplicateTransactionException.class);
        }

        @Test
        @DisplayName("throws IllegalArgumentException for negative amount")
        void negativeAmount() {
            assertThatThrownBy(() -> service.withdraw(walletId, txRequest("-1.00", null)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ─────────────────────────────────────────────
    // getBalance
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("getBalance")
    class GetBalance {

        @Test
        @DisplayName("returns walletId, balance and currency")
        void success() {
            given(walletRepository.findById(walletId)).willReturn(Optional.of(activeWallet));

            BalanceResponse response = service.getBalance(walletId);

            assertThat(response.walletId()).isEqualTo(walletId);
            assertThat(response.balance()).isEqualByComparingTo("500.00");
            assertThat(response.currency()).isEqualTo("USD");
        }

        @Test
        @DisplayName("throws ResourceNotFoundException when wallet does not exist")
        void walletNotFound() {
            given(walletRepository.findById(walletId)).willReturn(Optional.empty());

            assertThatThrownBy(() -> service.getBalance(walletId))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(walletId.toString());
        }
    }

    // ─────────────────────────────────────────────
    // getWalletById / getWalletByOwnerId
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("getWalletById / getWalletByOwnerId")
    class GetWallet {

        @Test
        @DisplayName("getWalletById returns full wallet response")
        void byId() {
            given(walletRepository.findById(walletId)).willReturn(Optional.of(activeWallet));

            WalletResponse response = service.getWalletById(walletId);

            assertThat(response.id()).isEqualTo(walletId);
            assertThat(response.status()).isEqualTo(WalletStatus.ACTIVE);
        }

        @Test
        @DisplayName("getWalletById throws ResourceNotFoundException for unknown id")
        void byIdNotFound() {
            given(walletRepository.findById(walletId)).willReturn(Optional.empty());

            assertThatThrownBy(() -> service.getWalletById(walletId))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("getWalletByOwnerId returns wallet for known owner")
        void byOwnerId() {
            UUID ownerId = UUID.randomUUID();
            activeWallet.setOwnerId(ownerId);
            given(walletRepository.findByOwnerId(ownerId)).willReturn(Optional.of(activeWallet));

            WalletResponse response = service.getWalletByOwnerId(ownerId);

            assertThat(response.ownerId()).isEqualTo(ownerId);
        }

        @Test
        @DisplayName("getWalletByOwnerId throws ResourceNotFoundException for unknown owner")
        void byOwnerIdNotFound() {
            UUID ownerId = UUID.randomUUID();
            given(walletRepository.findByOwnerId(ownerId)).willReturn(Optional.empty());

            assertThatThrownBy(() -> service.getWalletByOwnerId(ownerId))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(ownerId.toString());
        }
    }

    // ─────────────────────────────────────────────
    // getTransactions
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("getTransactions")
    class GetTransactions {

        @Test
        @DisplayName("returns paginated transactions for existing wallet")
        void success() {
            Transaction tx = stubTx(Transaction.builder()
                    .wallet(activeWallet).type(TransactionType.DEPOSIT)
                    .amount(new BigDecimal("100.00")).balanceAfter(new BigDecimal("600.00"))
                    .description("test").build());

            given(walletRepository.existsById(walletId)).willReturn(true);
            given(transactionRepository.findByWalletId(any(), any()))
                    .willReturn(new PageImpl<>(List.of(tx)));

            var page = service.getTransactions(walletId, PageRequest.of(0, 20));

            assertThat(page.getTotalElements()).isEqualTo(1);
            assertThat(page.getContent().get(0).type()).isEqualTo(TransactionType.DEPOSIT);
        }

        @Test
        @DisplayName("throws ResourceNotFoundException when wallet does not exist")
        void walletNotFound() {
            given(walletRepository.existsById(walletId)).willReturn(false);

            assertThatThrownBy(() -> service.getTransactions(walletId, PageRequest.of(0, 20)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    // ─────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────

    private Wallet wallet(UUID id, BigDecimal balance, WalletStatus status) {
        Wallet w = Wallet.builder()
                .ownerId(UUID.randomUUID())
                .balance(balance)
                .currency("USD")
                .status(status)
                .build();
        w.setId(id);
        w.setCreatedAt(LocalDateTime.now());
        w.setUpdatedAt(LocalDateTime.now());
        return w;
    }

    private TransactionRequest txRequest(String amount, String referenceId) {
        return new TransactionRequest(new BigDecimal(amount), "test description", referenceId);
    }

    private Transaction stubTx(Transaction tx) {
        tx.setId(UUID.randomUUID());
        if (tx.getCreatedAt() == null) tx.setCreatedAt(LocalDateTime.now());
        return tx;
    }
}
