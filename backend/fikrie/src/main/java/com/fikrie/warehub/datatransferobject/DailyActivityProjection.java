package com.fikrie.warehub.datatransferobject;

public interface DailyActivityProjection {
    Long getInventoryId();
    String getSku();
    String getName();
    String getCategory();
    long getTransactionCount();
    long getTotalQuantity();
}
