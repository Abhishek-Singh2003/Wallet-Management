package com.wallet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wallet.dto.BalanceResponse;
import com.wallet.dto.CreateWalletRequest;
import com.wallet.dto.TransactionRequest;
import com.wallet.dto.TransactionResponse;
import com.wallet.dto.WalletResponse;
import com.wallet.entity.TransactionType;
import com.wallet.entity.WalletStatus;
import com.wallet.exception.InsufficientFundsException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletAlreadyExistsException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.service.WalletService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(WalletController.class)
@DisplayName("WalletController Integration Tests")
class WalletControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  WalletService walletService;

    private static final String BASE = "/v1/wallets";

    // ─────────────────────────────────────────────
    // POST /v1/wallets — createWallet
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("POST /v1/wallets")
    class CreateWallet {

        @Test
        @DisplayName("201 Created with wallet body on valid request")
        void success() throws Exception {
            UUID ownerId = UUID.randomUUID();
            CreateWalletRequest req = new CreateWalletRequest(ownerId, "USD");
            WalletResponse resp = walletResponse(UUID.randomUUID(), ownerId, "0.00", "USD");

            given(walletService.createWallet(any())).willReturn(resp);

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.currency").value("USD"))
                    .andExpect(jsonPath("$.balance").value(0.0))
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
        }

        @Test
        @DisplayName("400 Bad Request when ownerId is missing")
        void missingOwnerId() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"currency\":\"USD\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.ownerId").exists());
        }

        @Test
        @DisplayName("400 Bad Request when currency is not 3 uppercase letters")
        void invalidCurrency() throws Exception {
            String body = objectMapper.writeValueAsString(
                    new CreateWalletRequest(UUID.randomUUID(), "us"));

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.currency").exists());
        }

        @Test
        @DisplayName("400 Bad Request on invalid JSON body")
        void invalidJson() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{invalid-json}"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("409 Conflict when wallet already exists for owner")
        void duplicateOwner() throws Exception {
            given(walletService.createWallet(any()))
                    .willThrow(new WalletAlreadyExistsException("Wallet already exists"));

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new CreateWalletRequest(UUID.randomUUID(), "USD"))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409));
        }
    }

    // ─────────────────────────────────────────────
    // GET /v1/wallets/{id}
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("GET /v1/wallets/{id}")
    class GetWallet {

        @Test
        @DisplayName("200 OK with wallet body for existing wallet")
        void success() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.getWalletById(id))
                    .willReturn(walletResponse(id, UUID.randomUUID(), "250.00", "EUR"));

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()))
                    .andExpect(jsonPath("$.currency").value("EUR"));
        }

        @Test
        @DisplayName("404 Not Found for unknown wallet id")
        void notFound() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.getWalletById(id))
                    .willThrow(new ResourceNotFoundException("Wallet not found: " + id));

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value(containsString("Wallet not found")));
        }

        @Test
        @DisplayName("400 Bad Request when id is not a valid UUID")
        void invalidUuid() throws Exception {
            mockMvc.perform(get(BASE + "/not-a-uuid"))
                    .andExpect(status().isBadRequest());
        }
    }

    // ─────────────────────────────────────────────
    // GET /v1/wallets/{id}/balance
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("GET /v1/wallets/{id}/balance")
    class GetBalance {

        @Test
        @DisplayName("200 OK with walletId, balance and currency")
        void success() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.getBalance(id))
                    .willReturn(new BalanceResponse(id, new BigDecimal("750.00"), "GBP"));

            mockMvc.perform(get(BASE + "/{id}/balance", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.walletId").value(id.toString()))
                    .andExpect(jsonPath("$.balance").value(750.00))
                    .andExpect(jsonPath("$.currency").value("GBP"));
        }

        @Test
        @DisplayName("404 Not Found for unknown wallet")
        void notFound() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.getBalance(id))
                    .willThrow(new ResourceNotFoundException("Wallet not found: " + id));

            mockMvc.perform(get(BASE + "/{id}/balance", id))
                    .andExpect(status().isNotFound());
        }
    }

    // ─────────────────────────────────────────────
    // POST /v1/wallets/{id}/deposit
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("POST /v1/wallets/{id}/deposit")
    class Deposit {

        @Test
        @DisplayName("200 OK with updated balance after deposit")
        void success() throws Exception {
            UUID id = UUID.randomUUID();
            TransactionRequest req = new TransactionRequest(new BigDecimal("300.00"), "salary", null);
            TransactionResponse resp = txResponse(id, TransactionType.DEPOSIT, "300.00", "800.00");

            given(walletService.deposit(any(), any())).willReturn(resp);

            mockMvc.perform(post(BASE + "/{id}/deposit", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.type").value("DEPOSIT"))
                    .andExpect(jsonPath("$.balanceAfter").value(800.00));
        }

        @Test
        @DisplayName("400 Bad Request when amount is zero")
        void zeroAmount() throws Exception {
            UUID id = UUID.randomUUID();
            String body = "{\"amount\":0,\"description\":\"test\"}";

            mockMvc.perform(post(BASE + "/{id}/deposit", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());
        }

        @Test
        @DisplayName("400 Bad Request when amount is negative")
        void negativeAmount() throws Exception {
            UUID id = UUID.randomUUID();
            String body = "{\"amount\":-100,\"description\":\"test\"}";

            mockMvc.perform(post(BASE + "/{id}/deposit", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("400 Bad Request when description is missing")
        void missingDescription() throws Exception {
            UUID id = UUID.randomUUID();
            String body = "{\"amount\":100}";

            mockMvc.perform(post(BASE + "/{id}/deposit", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.description").exists());
        }

        @Test
        @DisplayName("404 Not Found when wallet does not exist")
        void walletNotFound() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.deposit(any(), any()))
                    .willThrow(new ResourceNotFoundException("Wallet not found: " + id));

            mockMvc.perform(post(BASE + "/{id}/deposit", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new TransactionRequest(new BigDecimal("100"), "test", null))))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("422 Unprocessable Entity when wallet is not ACTIVE")
        void walletNotActive() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.deposit(any(), any()))
                    .willThrow(new WalletNotActiveException("Wallet is SUSPENDED"));

            mockMvc.perform(post(BASE + "/{id}/deposit", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new TransactionRequest(new BigDecimal("100"), "test", null))))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message").value(containsString("SUSPENDED")));
        }
    }

    // ─────────────────────────────────────────────
    // POST /v1/wallets/{id}/withdraw
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("POST /v1/wallets/{id}/withdraw")
    class Withdraw {

        @Test
        @DisplayName("200 OK with updated balance after withdrawal")
        void success() throws Exception {
            UUID id = UUID.randomUUID();
            TransactionResponse resp = txResponse(id, TransactionType.WITHDRAW, "200.00", "300.00");
            given(walletService.withdraw(any(), any())).willReturn(resp);

            mockMvc.perform(post(BASE + "/{id}/withdraw", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new TransactionRequest(new BigDecimal("200"), "rent", null))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.type").value("WITHDRAW"))
                    .andExpect(jsonPath("$.balanceAfter").value(300.00));
        }

        @Test
        @DisplayName("422 Unprocessable Entity on insufficient funds")
        void insufficientFunds() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.withdraw(any(), any()))
                    .willThrow(new InsufficientFundsException("Insufficient funds. Available: 50.00"));

            mockMvc.perform(post(BASE + "/{id}/withdraw", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new TransactionRequest(new BigDecimal("500"), "test", null))))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message").value(containsString("Insufficient funds")));
        }

        @Test
        @DisplayName("400 Bad Request when amount is missing")
        void missingAmount() throws Exception {
            UUID id = UUID.randomUUID();

            mockMvc.perform(post(BASE + "/{id}/withdraw", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"description\":\"test\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());
        }

        @Test
        @DisplayName("400 Bad Request on empty JSON body")
        void emptyBody() throws Exception {
            UUID id = UUID.randomUUID();

            mockMvc.perform(post(BASE + "/{id}/withdraw", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest());
        }
    }

    // ─────────────────────────────────────────────
    // GET /v1/wallets/{id}/transactions
    // ─────────────────────────────────────────────
    @Nested
    @DisplayName("GET /v1/wallets/{id}/transactions")
    class GetTransactions {

        @Test
        @DisplayName("200 OK with paginated transaction list")
        void success() throws Exception {
            UUID id = UUID.randomUUID();
            TransactionResponse tx = txResponse(id, TransactionType.DEPOSIT, "100.00", "600.00");
            given(walletService.getTransactions(any(), any()))
                    .willReturn(new PageImpl<>(List.of(tx)));

            mockMvc.perform(get(BASE + "/{id}/transactions", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(1)))
                    .andExpect(jsonPath("$.content[0].type").value("DEPOSIT"));
        }

        @Test
        @DisplayName("200 OK with empty page when no transactions exist")
        void emptyPage() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.getTransactions(any(), any()))
                    .willReturn(new PageImpl<>(List.of()));

            mockMvc.perform(get(BASE + "/{id}/transactions", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(0)));
        }

        @Test
        @DisplayName("404 Not Found when wallet does not exist")
        void walletNotFound() throws Exception {
            UUID id = UUID.randomUUID();
            given(walletService.getTransactions(any(), any()))
                    .willThrow(new ResourceNotFoundException("Wallet not found: " + id));

            mockMvc.perform(get(BASE + "/{id}/transactions", id))
                    .andExpect(status().isNotFound());
        }
    }

    // ─────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────

    private WalletResponse walletResponse(UUID id, UUID ownerId, String balance, String currency) {
        return new WalletResponse(id, ownerId, new BigDecimal(balance),
                currency, WalletStatus.ACTIVE, LocalDateTime.now(), LocalDateTime.now());
    }

    private TransactionResponse txResponse(UUID walletId, TransactionType type,
                                           String amount, String balanceAfter) {
        return new TransactionResponse(UUID.randomUUID(), walletId, type,
                new BigDecimal(amount), new BigDecimal(balanceAfter),
                "USD", "test", null, LocalDateTime.now());
    }
}
