package com.wallet.controller;

import com.wallet.dto.BalanceResponse;
import com.wallet.dto.CreateWalletRequest;
import com.wallet.dto.ErrorResponse;
import com.wallet.dto.TransactionRequest;
import com.wallet.dto.TransactionResponse;
import com.wallet.dto.WalletResponse;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/wallets")
@RequiredArgsConstructor
@Tag(name = "Wallet Management", description = "Create wallets, query balances, and manage wallet lifecycle")
public class WalletController {

    private final WalletService walletService;

    // ─────────────────────────────────────────────
    // Create Wallet
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Create a new wallet",
            description = """
                    Creates a new wallet for the given owner with a zero starting balance.
                    Each owner may hold exactly one wallet. The currency must be a valid
                    ISO-4217 three-letter uppercase code (e.g. USD, EUR, GBP).
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Wallet created successfully",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = WalletResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation failed — missing or invalid fields",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "status": 400,
                                      "message": "Validation failed",
                                      "errors": {
                                        "currency": "Currency must be uppercase letters",
                                        "ownerId": "Owner ID is required"
                                      },
                                      "timestamp": "2024-01-15T10:30:00Z"
                                    }
                                    """))),
            @ApiResponse(responseCode = "409", description = "A wallet already exists for this owner",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping
    ResponseEntity<WalletResponse> createWallet(@Valid @RequestBody CreateWalletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(walletService.createWallet(request));
    }

    // ─────────────────────────────────────────────
    // Get Wallet by ID
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Get wallet by ID",
            description = "Returns full wallet details including balance, currency, status, and timestamps."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = WalletResponse.class))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "status": 404,
                                      "message": "Wallet not found: 3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "timestamp": "2024-01-15T10:30:00Z"
                                    }
                                    """)))
    })
    @GetMapping("/{id}")
    ResponseEntity<WalletResponse> getWallet(
            @Parameter(description = "Wallet UUID", required = true, example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
            @PathVariable String id) {
        return ResponseEntity.ok(walletService.getWalletById(id));
    }

    // ─────────────────────────────────────────────
    // Get Wallet by Owner ID
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Get wallet by owner ID",
            description = "Looks up the wallet belonging to the specified owner. Useful when you know the user ID but not the wallet ID."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = WalletResponse.class))),
            @ApiResponse(responseCode = "404", description = "No wallet found for this owner",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/owner/{ownerId}")
    ResponseEntity<WalletResponse> getWalletByOwner(
            @Parameter(description = "Owner UUID", required = true)
            @PathVariable String ownerId) {
        return ResponseEntity.ok(walletService.getWalletByOwnerId(ownerId));
    }

    // ─────────────────────────────────────────────
    // Get Balance
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Get wallet balance",
            description = """
                    Returns only the current balance and currency for the wallet.
                    This is a lightweight read-only endpoint — no lock is acquired.
                    Use this for frequent balance polling.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Balance retrieved",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = BalanceResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "balance": 1500.0000,
                                      "currency": "USD"
                                    }
                                    """))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/{id}/balance")
    ResponseEntity<BalanceResponse> getBalance(
            @Parameter(description = "Wallet UUID", required = true)
            @PathVariable String id) {
        return ResponseEntity.ok(walletService.getBalance(id));
    }

    // ─────────────────────────────────────────────
    // Deposit
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Deposit funds into a wallet",
            description = """
                    Credits the wallet with the specified amount.

                    **Concurrency:** Acquires a `SELECT … FOR UPDATE` row-level lock on the wallet
                    row before modifying the balance. Concurrent deposit requests for the same wallet
                    are serialised at the database level — no lost updates are possible.

                    **Idempotency:** Provide a unique `referenceId` to guarantee exactly-once
                    processing. Submitting the same `referenceId` twice returns HTTP 409.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Deposit successful",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = TransactionResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "id": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                                      "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "type": "DEPOSIT",
                                      "amount": 500.0000,
                                      "balanceAfter": 1500.0000,
                                      "currency": "USD",
                                      "description": "Salary payment",
                                      "referenceId": "payroll-jan-2024",
                                      "createdAt": "2024-01-15T10:30:00Z"
                                    }
                                    """))),
            @ApiResponse(responseCode = "400", description = "Invalid request — amount ≤ 0 or missing description",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Duplicate referenceId — already processed",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "422", description = "Wallet is not ACTIVE (SUSPENDED or CLOSED)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/{id}/deposit")
    ResponseEntity<TransactionResponse> deposit(
            @Parameter(description = "Wallet UUID", required = true)
            @PathVariable String id,
            @Valid @RequestBody TransactionRequest request) {
        return ResponseEntity.ok(walletService.deposit(id, request));
    }

    // ─────────────────────────────────────────────
    // Withdraw
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Withdraw funds from a wallet",
            description = """
                    Debits the wallet by the specified amount.

                    **Concurrency:** Same `SELECT … FOR UPDATE` locking strategy as deposit.
                    The balance check and deduction happen atomically within the locked transaction,
                    preventing overdrafts even under 1000+ concurrent requests.

                    **Idempotency:** Provide a unique `referenceId` to guarantee exactly-once
                    processing.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Withdrawal successful",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = TransactionResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "id": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
                                      "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "type": "WITHDRAW",
                                      "amount": 200.0000,
                                      "balanceAfter": 1300.0000,
                                      "currency": "USD",
                                      "description": "Rent payment",
                                      "referenceId": null,
                                      "createdAt": "2024-01-15T11:00:00Z"
                                    }
                                    """))),
            @ApiResponse(responseCode = "400", description = "Invalid request — amount ≤ 0 or missing description",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Duplicate referenceId",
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
    @PostMapping("/{id}/withdraw")
    ResponseEntity<TransactionResponse> withdraw(
            @Parameter(description = "Wallet UUID", required = true)
            @PathVariable String id,
            @Valid @RequestBody TransactionRequest request) {
        return ResponseEntity.ok(walletService.withdraw(id, request));
    }

    // ─────────────────────────────────────────────
    // Transaction History
    // ─────────────────────────────────────────────

    @Operation(
            summary = "Get transaction history",
            description = """
                    Returns a paginated list of all transactions for the wallet, ordered by
                    creation time descending by default.

                    **Pagination:** Use `?page=0&size=20&sort=createdAt,desc` query parameters.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Transaction page returned"),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/{id}/transactions")
    ResponseEntity<Page<TransactionResponse>> getTransactions(
            @Parameter(description = "Wallet UUID", required = true)
            @PathVariable String id,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {
        return ResponseEntity.ok(walletService.getTransactions(id, pageable));
    }
}
