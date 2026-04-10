package com.wallet.concurrency;

import com.wallet.dto.CreateWalletRequest;
import com.wallet.dto.TransactionRequest;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.repository.TransactionRepository;
import com.wallet.repository.WalletRepository;
import com.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("Concurrency Tests — no lost updates under parallel requests")
class WalletConcurrencyTest {

    @Autowired WalletService walletService;
    @Autowired WalletRepository walletRepository;
    @Autowired TransactionRepository transactionRepository;

    private UUID walletId;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        walletRepository.deleteAll();

        UUID ownerId = UUID.randomUUID();
        walletService.createWallet(new CreateWalletRequest(ownerId, "USD"));
        walletId = walletRepository.findByOwnerId(ownerId).orElseThrow().getId();

        // Seed with enough balance for all concurrent withdrawals
        walletService.deposit(walletId,
                new TransactionRequest(new BigDecimal("100000.00"), "seed", null));
    }

    // ─────────────────────────────────────────────
    // Concurrent deposits
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("50 concurrent deposits — final balance equals sum of all deposits")
    void concurrentDeposits_noLostUpdates() throws InterruptedException {
        int threads = 50;
        BigDecimal depositAmount = new BigDecimal("100.00");
        BigDecimal seedBalance = walletRepository.findById(walletId).orElseThrow().getBalance();

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);
        AtomicInteger successCount = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();  // all threads start simultaneously
                    walletService.deposit(walletId,
                            new TransactionRequest(depositAmount, "concurrent deposit", null));
                    successCount.incrementAndGet();
                } catch (Exception ignored) {
                    // count failures separately
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        BigDecimal finalBalance = walletRepository.findById(walletId).orElseThrow().getBalance();
        BigDecimal expectedBalance = seedBalance.add(
                depositAmount.multiply(new BigDecimal(successCount.get())));

        assertThat(successCount.get()).isEqualTo(threads);
        assertThat(finalBalance).isEqualByComparingTo(expectedBalance);

        // Every successful deposit must have a corresponding transaction record
        long txCount = transactionRepository.findByWalletId(
                walletId, org.springframework.data.domain.PageRequest.of(0, Integer.MAX_VALUE))
                .getTotalElements();
        // +1 for the seed deposit in setUp
        assertThat(txCount).isEqualTo(threads + 1L);
    }

    // ─────────────────────────────────────────────
    // Concurrent withdrawals
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("50 concurrent withdrawals — balance never goes negative")
    void concurrentWithdrawals_balanceNeverNegative() throws InterruptedException {
        int threads = 50;
        BigDecimal withdrawAmount = new BigDecimal("100.00");

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failCount = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    walletService.withdraw(walletId,
                            new TransactionRequest(withdrawAmount, "concurrent withdrawal", null));
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failCount.incrementAndGet();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        BigDecimal finalBalance = walletRepository.findById(walletId).orElseThrow().getBalance();

        // Balance must never be negative — this is the core invariant
        assertThat(finalBalance).isGreaterThanOrEqualTo(BigDecimal.ZERO);

        // Successful withdrawals must exactly match the balance reduction
        BigDecimal seedBalance = new BigDecimal("100000.00");
        BigDecimal expectedBalance = seedBalance.subtract(
                withdrawAmount.multiply(new BigDecimal(successCount.get())));
        assertThat(finalBalance).isEqualByComparingTo(expectedBalance);

        // All 50 threads must have completed (success or controlled failure — no deadlocks)
        assertThat(successCount.get() + failCount.get()).isEqualTo(threads);
    }

    // ─────────────────────────────────────────────
    // Mixed concurrent deposits and withdrawals
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("mixed concurrent deposits and withdrawals — balance remains consistent")
    void mixedConcurrentOperations_balanceConsistent() throws InterruptedException {
        int depositThreads = 25;
        int withdrawThreads = 25;
        int totalThreads = depositThreads + withdrawThreads;
        BigDecimal amount = new BigDecimal("50.00");
        BigDecimal seedBalance = walletRepository.findById(walletId).orElseThrow().getBalance();

        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(totalThreads);
        AtomicInteger depositSuccess = new AtomicInteger();
        AtomicInteger withdrawSuccess = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < depositThreads; i++) {
            futures.add(executor.submit(() -> {
                try {
                    startLatch.await();
                    walletService.deposit(walletId,
                            new TransactionRequest(amount, "mixed deposit", null));
                    depositSuccess.incrementAndGet();
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            }));
        }

        for (int i = 0; i < withdrawThreads; i++) {
            futures.add(executor.submit(() -> {
                try {
                    startLatch.await();
                    walletService.withdraw(walletId,
                            new TransactionRequest(amount, "mixed withdrawal", null));
                    withdrawSuccess.incrementAndGet();
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            }));
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        BigDecimal finalBalance = walletRepository.findById(walletId).orElseThrow().getBalance();

        // Balance must never be negative
        assertThat(finalBalance).isGreaterThanOrEqualTo(BigDecimal.ZERO);

        // Final balance = seed + (successful deposits * amount) - (successful withdrawals * amount)
        BigDecimal expectedBalance = seedBalance
                .add(amount.multiply(new BigDecimal(depositSuccess.get())))
                .subtract(amount.multiply(new BigDecimal(withdrawSuccess.get())));
        assertThat(finalBalance).isEqualByComparingTo(expectedBalance);
    }

    // ─────────────────────────────────────────────
    // Idempotency under concurrency
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("same referenceId submitted concurrently — only one transaction persisted")
    void idempotency_concurrentDuplicates() throws InterruptedException {
        int threads = 20;
        String sharedReferenceId = "idempotency-race-" + UUID.randomUUID();
        BigDecimal seedBalance = walletRepository.findById(walletId).orElseThrow().getBalance();

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);
        AtomicInteger successCount = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    walletService.deposit(walletId,
                            new TransactionRequest(new BigDecimal("100.00"),
                                    "idempotent deposit", sharedReferenceId));
                    successCount.incrementAndGet();
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        // Exactly one transaction must have been committed
        assertThat(successCount.get()).isEqualTo(1);

        BigDecimal finalBalance = walletRepository.findById(walletId).orElseThrow().getBalance();
        // Balance increased by exactly one deposit amount
        assertThat(finalBalance).isEqualByComparingTo(seedBalance.add(new BigDecimal("100.00")));

        long txWithRef = transactionRepository.findByWalletId(
                walletId, org.springframework.data.domain.PageRequest.of(0, Integer.MAX_VALUE))
                .getContent().stream()
                .filter(tx -> sharedReferenceId.equals(tx.getReferenceId()))
                .count();
        assertThat(txWithRef).isEqualTo(1);
    }

    // ─────────────────────────────────────────────
    // Wallet not found under concurrency
    // ─────────────────────────────────────────────

    @Test
    @DisplayName("concurrent requests to non-existent wallet — all return ResourceNotFoundException")
    void concurrentRequestsToMissingWallet() throws InterruptedException {
        UUID missingId = UUID.randomUUID();
        int threads = 10;

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);
        AtomicInteger notFoundCount = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    walletService.getBalance(missingId);
                } catch (com.wallet.exception.ResourceNotFoundException e) {
                    notFoundCount.incrementAndGet();
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        assertThat(notFoundCount.get()).isEqualTo(threads);
    }
}
