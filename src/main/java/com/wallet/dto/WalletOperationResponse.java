package com.wallet.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WalletOperationResponse(
        String walletId,
        OperationType operationType,
        BigDecimal amount,
        BigDecimal balance,
        String currency,
        String transactionId,
        LocalDateTime processedAt
) {}
