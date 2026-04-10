package com.wallet.dto;

import com.wallet.entity.WalletStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WalletResponse(
        String id,
        String ownerId,
        BigDecimal balance,
        String currency,
        WalletStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {}
