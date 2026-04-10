package com.wallet.service;

import com.wallet.dto.BalanceResponse;
import com.wallet.dto.CreateWalletRequest;
import com.wallet.dto.TransactionRequest;
import com.wallet.dto.TransactionResponse;
import com.wallet.dto.WalletResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface WalletService {

    WalletResponse createWallet(CreateWalletRequest request);

    WalletResponse getWalletById(String id);

    WalletResponse getWalletByOwnerId(String ownerId);

    TransactionResponse deposit(String walletId, TransactionRequest request);

    TransactionResponse withdraw(String walletId, TransactionRequest request);

    BalanceResponse getBalance(String walletId);

    Page<TransactionResponse> getTransactions(String walletId, Pageable pageable);
}
