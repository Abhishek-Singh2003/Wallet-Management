package com.wallet.dto;

import java.math.BigDecimal;

public record BalanceResponse(
        String walletId,
        BigDecimal balance,
        String currency
) {}
