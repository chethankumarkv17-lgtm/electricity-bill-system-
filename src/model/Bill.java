package model;

import java.math.BigDecimal;

/**
 * Represents a monthly electricity bill with snapshotted rates and amount.
 */
public class Bill {
    private final String billId;
    private final String consumerNumber;
    private final String month;
    private final int previousReading;
    private final int currentReading;
    private final int units;
    private final String ratesBreakdown;
    private final BigDecimal amount;
    private String status; // UNPAID, PAID, CANCELLED
    private final boolean unusualUsage;

    public Bill(String billId, String consumerNumber, String month,
                int previousReading, int currentReading, int units,
                String ratesBreakdown, BigDecimal amount, String status, boolean unusualUsage) {
        this.billId = billId;
        this.consumerNumber = consumerNumber;
        this.month = month;
        this.previousReading = previousReading;
        this.currentReading = currentReading;
        this.units = units;
        this.ratesBreakdown = ratesBreakdown;
        this.amount = amount;
        this.status = status;
        this.unusualUsage = unusualUsage;
    }

    public String getBillId() {
        return billId;
    }

    public String getConsumerNumber() {
        return consumerNumber;
    }

    public String getMonth() {
        return month;
    }

    public int getPreviousReading() {
        return previousReading;
    }

    public int getCurrentReading() {
        return currentReading;
    }

    public int getUnits() {
        return units;
    }

    public String getRatesBreakdown() {
        return ratesBreakdown;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isUnusualUsage() {
        return unusualUsage;
    }
}
