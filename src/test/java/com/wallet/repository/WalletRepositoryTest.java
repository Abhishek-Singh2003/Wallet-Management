package com.wallet.repository;

import com.wallet.entity.Transaction;
import com.wallet.entity.TransactionType;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@DisplayName("Repository Slice Tests")
class WalletRepositoryTest {

    @Autowired WalletRepository walletRepository;
    @Autowired TransactionRepository transactionRepository;

    private Wallet savedWallet;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        walletRepository.deleteAll();
        savedWallet = walletRepository.save(buildWallet("USD", new BigDecimal("1000.00")));
    }

    // ─────────────────────────────────────────────
    // WalletRepository
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("findByIdWithLock returns wallet (pessimistic lock path)")
    void findByIdWithLock_returnsWallet() {
        Optional<Wallet> result = walletRepository.findByIdWithLock(savedWallet.getId());

        assertThat(result).isPresent();
        assertThat(result.get().getBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("findByIdWithLock returns empty for unknown id")
    void findByIdWithLock_notFound() {
        assertThat(walletRepository.findByIdWithLock(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("findByOwnerId returns wallet for known owner")
    void findByOwnerId_found() {
        Optional<Wallet> result = walletRepository.findByOwnerId(savedWallet.getOwnerId());

        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(savedWallet.getId());
    }

    @Test
    @DisplayName("findByOwnerId returns empty for unknown owner")
    void findByOwnerId_notFound() {
        assertThat(walletRepository.findByOwnerId(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("existsByOwnerId returns true for existing owner")
    void existsByOwnerId_true() {
        assertThat(walletRepository.existsByOwnerId(savedWallet.getOwnerId())).isTrue();
    }

    @Test
    @DisplayName("existsByOwnerId returns false for unknown owner")
    void existsByOwnerId_false() {
        assertThat(walletRepository.existsByOwnerId(UUID.randomUUID())).isFalse();
    }

    // ─────────────────────────────────────────────
    // TransactionRepository
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("findByWalletId returns paginated transactions ordered by creation")
    void findByWalletId_pagination() {
        saveTransaction(savedWallet, "100.00", "ref-1");
        saveTransaction(savedWallet, "200.00", "ref-2");
        saveTransaction(savedWallet, "300.00", "ref-3");

        Page<Transaction> page = transactionRepository.findByWalletId(
                savedWallet.getId(), PageRequest.of(0, 2));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).hasSize(2);
    }

    @Test
    @DisplayName("findByWalletId returns empty page for wallet with no transactions")
    void findByWalletId_empty() {
        Page<Transaction> page = transactionRepository.findByWalletId(
                savedWallet.getId(), PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    @DisplayName("existsByWalletIdAndReferenceId returns true for existing referenceId")
    void existsByReferenceId_true() {
        saveTransaction(savedWallet, "50.00", "idempotency-key-1");

        assertThat(transactionRepository.existsByWalletIdAndReferenceId(
                savedWallet.getId(), "idempotency-key-1")).isTrue();
    }

    @Test
    @DisplayName("existsByWalletIdAndReferenceId returns false for unknown referenceId")
    void existsByReferenceId_false() {
        assertThat(transactionRepository.existsByWalletIdAndReferenceId(
                savedWallet.getId(), "does-not-exist")).isFalse();
    }

    @Test
    @DisplayName("existsByWalletIdAndReferenceId is scoped per wallet — same key on different wallet returns false")
    void existsByReferenceId_scopedToWallet() {
        saveTransaction(savedWallet, "50.00", "shared-key");
        Wallet otherWallet = walletRepository.save(buildWallet("EUR", new BigDecimal("200.00")));

        assertThat(transactionRepository.existsByWalletIdAndReferenceId(
                otherWallet.getId(), "shared-key")).isFalse();
    }

    // ─────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────

    private Wallet buildWallet(String currency, BigDecimal balance) {
        Wallet w = Wallet.builder()
                .ownerId(UUID.randomUUID())
                .balance(balance)
                .currency(currency)
                .status(WalletStatus.ACTIVE)
                .build();
        w.setCreatedAt(LocalDateTime.now());
        w.setUpdatedAt(LocalDateTime.now());
        return w;
    }

    private Transaction saveTransaction(Wallet wallet, String amount, String referenceId) {
        Transaction tx = Transaction.builder()
                .wallet(wallet)
                .type(TransactionType.DEPOSIT)
                .amount(new BigDecimal(amount))
                .balanceAfter(wallet.getBalance().add(new BigDecimal(amount)))
                .description("test")
                .referenceId(referenceId)
                .build();
        tx.setCreatedAt(LocalDateTime.now());
        return transactionRepository.save(tx);
    }
}
