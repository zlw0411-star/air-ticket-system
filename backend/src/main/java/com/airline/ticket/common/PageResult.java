package com.airline.ticket.common;

import java.util.List;

public class PageResult<T> {
    public static final int MAX_PAGE_SIZE = 100;

    private long total;
    private List<T> records;

    public PageResult() {}

    public PageResult(long total, List<T> records) {
        this.total = total;
        this.records = records;
    }

    public static int clampPage(int page) {
        return Math.max(1, page);
    }

    public static int clampSize(int size) {
        return Math.min(Math.max(1, size), MAX_PAGE_SIZE);
    }

    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }
    public List<T> getRecords() { return records; }
    public void setRecords(List<T> records) { this.records = records; }
}
