package com.wallet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wallet.dto.BalanceResponse;
import com.wallet.dto.OperationType;
import com.wallet.dto.TransactionResponse;
import com.wallet.dto.WalletOperationRequest;
import com.wallet.entity.TransactionType;
import com.wallet.exception.InsufficientFundsException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.service.WalletService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(WalletOperationController.class)
@DisplayName("WalletOperationController Tests")
class WalletOperationControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  WalletService walletService;

    // ─────────────────────────────────────────────
    // POST /v1/wallet
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("POST /v1/wallet")
    class Operate {

        @Test
        @DisplayName("200 OK — DEPOSIT routes to walletService.deposit")
        void deposit_success() throws Exception {
            UUID walletId = UUID.randomUUID();
            WalletOperationRequest req = new WalletOperationRequest(
                    walletId, OperationType.DEPOSIT, new BigDecimal("500.00"));

            given(walletService.deposit(any(), any())).willReturn(txResponse(walletId,
                    TransactionType.DEPOSIT, "500.00", "1500.00"));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.walletId").value(walletId.toString()))
                    .andExpect(jsonPath("$.operationType").value("DEPOSIT"))
                    .andExpect(jsonPath("$.balance").value(1500.00))
                    .andExpect(jsonPath("$.currency").value("USD"))
                    .andExpect(jsonPath("$.transactionId").exists())
                    .andExpect(jsonPath("$.processedAt").exists());
        }

        @Test
        @DisplayName("200 OK — WITHDRAW routes to walletService.withdraw")
        void withdraw_success() throws Exception {
            UUID walletId = UUID.randomUUID();
            WalletOperationRequest req = new WalletOperationRequest(
                    walletId, OperationType.WITHDRAW, new BigDecimal("200.00"));

            given(walletService.withdraw(any(), any())).willReturn(txResponse(walletId,
                    TransactionType.WITHDRAW, "200.00", "800.00"));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.operationType").value("WITHDRAW"))
                    .andExpect(jsonPath("$.balance").value(800.00));
        }

        @Test
        @DisplayName("400 Bad Request when walletId is missing")
        void missingWalletId() throws Exception {
            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"operationType\":\"DEPOSIT\",\"amount\":100}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.walletId").exists());
        }

        @Test
        @DisplayName("400 Bad Request when operationType is missing")
        void missingOperationType() throws Exception {
            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"walletId\":\"" + UUID.randomUUID() + "\",\"amount\":100}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.operationType").exists());
        }

        @Test
        @DisplayName("400 Bad Request when amount is zero")
        void zeroAmount() throws Exception {
            String body = objectMapper.writeValueAsString(
                    new WalletOperationRequest(UUID.randomUUID(), OperationType.DEPOSIT, BigDecimal.ZERO));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());
        }

        @Test
        @DisplayName("400 Bad Request when amount is negative")
        void negativeAmount() throws Exception {
            String body = objectMapper.writeValueAsString(
                    new WalletOperationRequest(UUID.randomUUID(), OperationType.WITHDRAW,
                            new BigDecimal("-50.00")));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("400 Bad Request on invalid JSON")
        void invalidJson() throws Exception {
            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{bad json"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("400 Bad Request when operationType is an unknown value")
        void unknownOperationType() throws Exception {
            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"walletId\":\"" + UUID.randomUUID()
                                    + "\",\"operationType\":\"TRANSFER\",\"amount\":100}"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("404 Not Found when wallet does not exist")
        void walletNotFound() throws Exception {
            UUID walletId = UUID.randomUUID();
            given(walletService.deposit(any(), any()))
                    .willThrow(new ResourceNotFoundException("Wallet not found: " + walletId));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new WalletOperationRequest(walletId, OperationType.DEPOSIT,
                                            new BigDecimal("100")))))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value(containsString("Wallet not found")));
        }

        @Test
        @DisplayName("422 Unprocessable Entity on insufficient funds")
        void insufficientFunds() throws Exception {
            UUID walletId = UUID.randomUUID();
            given(walletService.withdraw(any(), any()))
                    .willThrow(new InsufficientFundsException("Insufficient funds. Available: 10.00"));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new WalletOperationRequest(walletId, OperationType.WITHDRAW,
                                            new BigDecimal("500")))))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message").value(containsString("Insufficient funds")));
        }

        @Test
        @DisplayName("422 Unprocessable Entity when wallet is not ACTIVE")
        void walletNotActive() throws Exception {
            UUID walletId = UUID.randomUUID();
            given(walletService.deposit(any(), any()))
                    .willThrow(new WalletNotActiveException("Wallet is CLOSED"));

            mockMvc.perform(post("/v1/wallet")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new WalletOperationRequest(walletId, OperationType.DEPOSIT,
                                            new BigDecimal("100")))))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message").value(containsString("CLOSED")));
        }
    }

    // ─────────────────────────────────────────────
    // GET /v1/wallets/{walletId}
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("GET /v1/wallets/{walletId}")
    class GetWallet {

        @Test
        @DisplayName("200 OK with walletId, balance and currency")
        void success() throws Exception {
            UUID walletId = UUID.randomUUID();
            given(walletService.getBalance(walletId))
                    .willReturn(new BalanceResponse(walletId, new BigDecimal("1200.00"), "USD"));

            mockMvc.perform(get("/v1/wallets/{walletId}", walletId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.walletId").value(walletId.toString()))
                    .andExpect(jsonPath("$.balance").value(1200.00))
                    .andExpect(jsonPath("$.currency").value("USD"));
        }

        @Test
        @DisplayName("404 Not Found for unknown walletId")
        void notFound() throws Exception {
            UUID walletId = UUID.randomUUID();
            given(walletService.getBalance(walletId))
                    .willThrow(new ResourceNotFoundException("Wallet not found: " + walletId));

            mockMvc.perform(get("/v1/wallets/{walletId}", walletId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404));
        }

        @Test
        @DisplayName("400 Bad Request when walletId is not a valid UUID")
        void invalidUuid() throws Exception {
            mockMvc.perform(get("/v1/wallets/not-a-uuid"))
                    .andExpect(status().isBadRequest());
        }
    }

    // ─────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────

    private TransactionResponse txResponse(UUID walletId, TransactionType type,
                                           String amount, String balanceAfter) {
        return new TransactionResponse(UUID.randomUUID(), walletId, type,
                new BigDecimal(amount), new BigDecimal(balanceAfter),
                "USD", type.name(), null, LocalDateTime.now());
    }
}
