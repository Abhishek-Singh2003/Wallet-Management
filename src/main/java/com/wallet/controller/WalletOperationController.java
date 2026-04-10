package com.wallet.controller;

import com.wallet.dto.BalanceResponse;
import com.wallet.dto.ErrorResponse;
import com.wallet.dto.OperationType;
import com.wallet.dto.TransactionRequest;
import com.wallet.dto.TransactionResponse;
import com.wallet.dto.WalletOperationRequest;
import com.wallet.dto.WalletOperationResponse;
import com.wallet.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Unified operation endpoint that accepts both DEPOSIT and WITHDRAW in a single route.
 * This controller implements the simplified API spec used by external clients.
 *
 * Route layout:
 *   POST /api/v1/wallet              — unified DEPOSIT / WITHDRAW operation
 *   GET  /api/v1/wallets/{walletId}  — lightweight balance lookup
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Wallet Operations", description = "Unified deposit/withdraw endpoint and balance lookup")
public class WalletOperationController {

    private final WalletService walletService;

    // ─────────────────────────────────────────────
    // Unified Operation Endpoint
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Execute a wallet operation (DEPOSIT or WITHDRAW)",
            description = """
                    Single unified endpoint for both deposit and withdrawal operations.
                    The `operationType` field determines the direction of the transaction.

                    **DEPOSIT** — adds `amount` to the wallet balance.
                    **WITHDRAW** — subtracts `amount` from the wallet balance; fails with 422
                    if the balance is insufficient.

                    **Concurrency safety:** Both operations acquire a PostgreSQL row-level
                    `SELECT … FOR UPDATE` lock, ensuring no two concurrent requests can
                    corrupt the balance of the same wallet.

                    **Idempotency:** Not supported on this endpoint. Use
                    `POST /v1/wallets/{id}/deposit` or `POST /v1/wallets/{id}/withdraw`
                    with a `referenceId` for idempotent processing.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Operation completed successfully",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = WalletOperationResponse.class),
                            examples = {
                                    @ExampleObject(name = "Deposit response", value = """
                                            {
                                              "walletId":      "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                              "operationType": "DEPOSIT",
                                              "amount":        500.0000,
                                              "balance":       1500.0000,
                                              "currency":      "USD",
                                              "transactionId": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                                              "processedAt":   "2024-01-15T10:30:00Z"
                                            }
                                            """),
                                    @ExampleObject(name = "Withdraw response", value = """
                                            {
                                              "walletId":      "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                              "operationType": "WITHDRAW",
                                              "amount":        200.0000,
                                              "balance":       1300.0000,
                                              "currency":      "USD",
                                              "transactionId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                                              "processedAt":   "2024-01-15T11:00:00Z"
                                            }
                                            """)
                            })),
            @ApiResponse(responseCode = "400", description = "Validation failed — missing or invalid fields",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "status": 400,
                                      "message": "Validation failed",
                                      "errors": {
                                        "walletId":      "walletId is required",
                                        "operationType": "operationType is required",
                                        "amount":        "amount must be greater than zero"
                                      },
                                      "timestamp": "2024-01-15T10:30:00Z"
                                    }
                                    """))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "status": 404,
                                      "message": "Wallet not found: 3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "timestamp": "2024-01-15T10:30:00Z"
                                    }
                                    """))),
            @ApiResponse(responseCode = "409", description = "Optimistic lock conflict — retry the request",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "422", description = "Insufficient funds or wallet not ACTIVE",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "status": 422,
                                      "message": "Insufficient funds. Available: 50.0000 USD, requested: 200.0000",
                                      "timestamp": "2024-01-15T11:00:00Z"
                                    }
                                    """)))
    })
    @PostMapping("/v1/wallet")
    ResponseEntity<WalletOperationResponse> operate(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Wallet operation payload",
                    required = true,
                    content = @Content(examples = {
                            @ExampleObject(name = "Deposit 500 USD", value = """
                                    {
                                      "walletId":      "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "operationType": "DEPOSIT",
                                      "amount":        500
                                    }
                                    """),
                            @ExampleObject(name = "Withdraw 200 USD", value = """
                                    {
                                      "walletId":      "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "operationType": "WITHDRAW",
                                      "amount":        200
                                    }
                                    """)
                    }))
            @Valid @RequestBody WalletOperationRequest request) {

        TransactionRequest txRequest = new TransactionRequest(
                request.amount(),
                request.operationType().name(),
                null
        );

        TransactionResponse tx = request.operationType() == OperationType.DEPOSIT
                ? walletService.deposit(request.walletId(), txRequest)
                : walletService.withdraw(request.walletId(), txRequest);

        return ResponseEntity.ok(new WalletOperationResponse(
                tx.walletId(),
                request.operationType(),
                tx.amount(),
                tx.balanceAfter(),
                tx.currency(),
                tx.id(),
                tx.createdAt()
        ));
    }

    // ─────────────────────────────────────────────
    // Balance Lookup
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Get wallet balance by wallet ID",
            description = """
                    Lightweight read-only endpoint that returns the current balance and currency.
                    No lock is acquired — safe for high-frequency polling.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Balance retrieved successfully",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = BalanceResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "walletId":  "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "balance":   1500.0000,
                                      "currency":  "USD"
                                    }
                                    """))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/v1/wallets/{walletId}")
    ResponseEntity<BalanceResponse> getWallet(
            @Parameter(description = "Wallet UUID", required = true,
                    example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
            @PathVariable String walletId) {
        return ResponseEntity.ok(walletService.getBalance(walletId));
    }
}
