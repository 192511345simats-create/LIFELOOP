package com.lifeloop.money;

import com.lifeloop.money.MoneyDtos.*;
import java.util.List;

public interface MoneyService {
    MoneySummaryResponse getSummary(Long userId);
    List<CategoryResponse> listCategories(Long userId);
    CategoryResponse createCategory(Long userId, CategoryRequest request, String ipAddress);
    void deleteCategory(Long userId, Long categoryId, String ipAddress);
    List<FinancialRecordResponse> listRecords(Long userId, MoneyFilter filter);
    FinancialRecordDetailResponse getRecordDetail(Long userId, Long recordId, String ipAddress);
    FinancialRecordResponse createRecord(Long userId, FinancialRecordRequest request, String ipAddress);
    FinancialRecordResponse updateRecord(Long userId, Long recordId, FinancialRecordRequest request, String ipAddress);
    void deleteRecord(Long userId, Long recordId, String ipAddress);
    List<RepaymentResponse> listRepayments(Long userId, Long recordId, String ipAddress);
    FinancialRecordDetailResponse recordRepayment(Long userId, Long recordId, RepaymentRequest request, String ipAddress);
}
