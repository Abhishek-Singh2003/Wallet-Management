package com.wallet.dto;

import com.wallet.entity.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TransactionResponse(
        String id,
        String walletId,
        TransactionType type,
        BigDecimal amount,
        BigDecimal balanceAfter,
        String currency,
        String description,
        String referenceId,
        LocalDateTime createdAt
) {}
