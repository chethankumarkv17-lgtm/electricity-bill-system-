package service;

import model.Bill;
import model.Customer;
import model.Tariff;
import storage.FileStore;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles three-slab tariffs, bill generation, cancellation, demo payment, and usage alerts.
 */
public class BillingService {
    private static final String TARIFF_FILE = "tariff.csv";
    private static final String BILLS_FILE = "bills.csv";
    private static final BigDecimal ALERT_MULTIPLIER = new BigDecimal("1.5");

    private final FileStore fileStore;
    private final CustomerService customerService;
    private final ActivityLog activityLog;

    private final List<Tariff> tariffs = new ArrayList<>();
    private final List<Bill> bills = new ArrayList<>();
    private int nextBillNumber = 1001;

    public BillingService(FileStore fileStore, CustomerService customerService, ActivityLog activityLog) throws IOException {
        this.fileStore = fileStore;
        this.customerService = customerService;
        this.activityLog = activityLog;
        loadOrSeedTariff();
        loadBills();
    }

    private void loadOrSeedTariff() throws IOException {
        if (!fileStore.exists(TARIFF_FILE)) {
            tariffs.clear();
            tariffs.add(new Tariff(100, new BigDecimal("4.00")));
            tariffs.add(new Tariff(200, new BigDecimal("6.00")));
            tariffs.add(new Tariff(Integer.MAX_VALUE, new BigDecimal("8.00")));
            saveTariff();
            return;
        }
        List<String> lines = fileStore.readLines(TARIFF_FILE);
        tariffs.clear();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || (i == 0 && line.startsWith("slab_limit,"))) {
                continue;
            }
            String[] parts = line.split(",", -1);
            if (parts.length < 2) {
                continue;
            }
            try {
                String limitStr = parts[0].trim();
                int limit = "MAX".equalsIgnoreCase(limitStr) ? Integer.MAX_VALUE : Integer.parseInt(limitStr);
                BigDecimal rate = new BigDecimal(parts[1].trim()).setScale(2, RoundingMode.HALF_UP);
                tariffs.add(new Tariff(limit, rate));
            } catch (NumberFormatException e) {
                System.err.println("Skipping malformed tariff row: " + line);
            }
        }
    }

    private void loadBills() throws IOException {
        bills.clear();
        if (!fileStore.exists(BILLS_FILE)) {
            return;
        }
        List<String> lines = fileStore.readLines(BILLS_FILE);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || (i == 0 && line.startsWith("bill_id,"))) {
                continue;
            }
            String[] parts = line.split(",", -1);
            if (parts.length < 10) {
                continue;
            }
            try {
                String billId = parts[0].trim();
                String consumerNumber = parts[1].trim();
                String month = parts[2].trim();
                int prev = Integer.parseInt(parts[3].trim());
                int curr = Integer.parseInt(parts[4].trim());
                int units = Integer.parseInt(parts[5].trim());
                String breakdown = parts[6].trim();
                BigDecimal amount = new BigDecimal(parts[7].trim()).setScale(2, RoundingMode.HALF_UP);
                String status = parts[8].trim();
                boolean unusual = Boolean.parseBoolean(parts[9].trim());

                bills.add(new Bill(billId, consumerNumber, month, prev, curr, units, breakdown, amount, status, unusual));
                if (billId.startsWith("B")) {
                    int num = Integer.parseInt(billId.substring(1));
                    if (num >= nextBillNumber) {
                        nextBillNumber = num + 1;
                    }
                }
            } catch (NumberFormatException e) {
                System.err.println("Skipping malformed bill row: " + line);
            }
        }
    }

    public synchronized List<Tariff> getTariffs() {
        return new ArrayList<>(tariffs);
    }

    public synchronized CustomerService.ActionResult updateTariff(String adminId, String limit1Str, String rate1Str,
                                                                  String limit2Str, String rate2Str, String rate3Str) throws IOException {
        try {
            int limit1 = Integer.parseInt(limit1Str.trim());
            int limit2 = Integer.parseInt(limit2Str.trim());
            BigDecimal rate1 = new BigDecimal(rate1Str.trim()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal rate2 = new BigDecimal(rate2Str.trim()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal rate3 = new BigDecimal(rate3Str.trim()).setScale(2, RoundingMode.HALF_UP);

            if (limit1 <= 0 || limit2 <= limit1) {
                return CustomerService.ActionResult.error("Slab 1 limit must be > 0 and Slab 2 limit must be > Slab 1 limit.");
            }
            if (rate1.compareTo(BigDecimal.ZERO) < 0 || rate2.compareTo(BigDecimal.ZERO) < 0 || rate3.compareTo(BigDecimal.ZERO) < 0) {
                return CustomerService.ActionResult.error("Tariff rates cannot be negative.");
            }

            tariffs.clear();
            tariffs.add(new Tariff(limit1, rate1));
            tariffs.add(new Tariff(limit2, rate2));
            tariffs.add(new Tariff(Integer.MAX_VALUE, rate3));
            saveTariff();
            activityLog.log(adminId, "TARIFF_UPDATED (0-" + limit1 + "@" + rate1 + " | " + (limit1 + 1) + "-" + limit2 + "@" + rate2 + " | >" + limit2 + "@" + rate3 + ")");
            return CustomerService.ActionResult.ok("Three-slab tariff updated. Existing bills keep their original rates.");
        } catch (Exception e) {
            return CustomerService.ActionResult.error("Invalid tariff numbers. Please enter valid limits and decimal rates.");
        }
    }

    public synchronized CustomerService.ActionResult generateBill(String adminId, String consumerNumber, String month,
                                                                  String prevStr, String currStr) throws IOException {
        String cn = consumerNumber == null ? "" : consumerNumber.trim();
        Customer customer = customerService.findByConsumerNumber(cn);
        if (customer == null) {
            return CustomerService.ActionResult.error("Customer '" + cn + "' not found.");
        }

        String m = month == null ? "" : month.trim();
        YearMonth billingMonth;
        try {
            billingMonth = YearMonth.parse(m);
        } catch (DateTimeParseException e) {
            return CustomerService.ActionResult.error("Month must be a valid YYYY-MM value (e.g. 2026-12).");
        }
        if (billingMonth.isAfter(YearMonth.now())) {
            return CustomerService.ActionResult.error("Cannot generate a bill for a future month (" + m + ").");
        }

        int prev;
        int curr;
        try {
            prev = Integer.parseInt(prevStr.trim());
            curr = Integer.parseInt(currStr.trim());
        } catch (Exception e) {
            return CustomerService.ActionResult.error("Meter readings must be valid whole numbers.");
        }

        if (prev < 0 || curr < 0) {
            return CustomerService.ActionResult.error("Meter readings cannot be negative.");
        }
        if (curr < prev) {
            return CustomerService.ActionResult.error("Current reading (" + curr + ") cannot be less than previous reading (" + prev + ").");
        }

        for (Bill b : bills) {
            if (b.getConsumerNumber().equals(cn) && b.getMonth().equals(m) && !"CANCELLED".equals(b.getStatus())) {
                return CustomerService.ActionResult.error("An active bill already exists for " + cn + " in " + m + " (" + b.getBillId() + ").");
            }
        }

        int units = curr - prev;
        boolean unusual = isUnusualUsage(cn, units);
        CalculationResult calc = calculateAmount(units);

        String billId = "B" + (nextBillNumber++);
        Bill bill = new Bill(billId, cn, m, prev, curr, units, calc.breakdown, calc.total, "UNPAID", unusual);
        bills.add(bill);
        saveBills();

        activityLog.log(adminId, "BILL_GENERATED (" + billId + " for " + cn + " " + m + ": " + units + " units = " + calc.total + ")");
        String msg = "Generated bill " + billId + " for " + cn + ": " + units + " units, Total = " + calc.total;
        if (unusual) {
            msg += " [UNUSUAL USAGE ALERT: >50% above customer's average]";
        }
        return CustomerService.ActionResult.ok(msg);
    }

    public synchronized CustomerService.ActionResult cancelLatestUnpaidBill(String adminId, String consumerNumber) throws IOException {
        String cn = consumerNumber == null ? "" : consumerNumber.trim();
        Bill latestActive = null;
        for (int i = bills.size() - 1; i >= 0; i--) {
            Bill b = bills.get(i);
            if (b.getConsumerNumber().equals(cn) && !"CANCELLED".equals(b.getStatus())) {
                latestActive = b;
                break;
            }
        }
        if (latestActive == null) {
            return CustomerService.ActionResult.error("No active bill found for customer '" + cn + "'.");
        }
        if (!"UNPAID".equals(latestActive.getStatus())) {
            return CustomerService.ActionResult.error("Latest bill (" + latestActive.getBillId() + ") is already PAID and cannot be cancelled.");
        }

        latestActive.setStatus("CANCELLED");
        saveBills();
        activityLog.log(adminId, "BILL_CANCELLED (" + latestActive.getBillId() + " for " + cn + ")");
        return CustomerService.ActionResult.ok("Cancelled latest unpaid bill " + latestActive.getBillId() + " for " + cn + ".");
    }

    public synchronized CustomerService.ActionResult payBill(String customerId, String billId) throws IOException {
        Bill target = findById(billId);
        if (target == null || !target.getConsumerNumber().equals(customerId)) {
            return CustomerService.ActionResult.error("Bill not found.");
        }
        if ("PAID".equals(target.getStatus())) {
            return CustomerService.ActionResult.error("Bill " + target.getBillId() + " is already PAID and cannot be paid again.");
        }
        if ("CANCELLED".equals(target.getStatus())) {
            return CustomerService.ActionResult.error("Bill " + target.getBillId() + " was cancelled and cannot be paid.");
        }

        target.setStatus("PAID");
        saveBills();
        activityLog.log(customerId, "BILL_PAID (" + target.getBillId() + " amount=" + target.getAmount() + ")");
        return CustomerService.ActionResult.ok("Demo payment successful for bill " + target.getBillId() + " (" + target.getAmount() + ").");
    }

    public synchronized List<Bill> getAllBills() {
        return new ArrayList<>(bills);
    }

    public synchronized List<Bill> getBillsForCustomer(String consumerNumber) {
        List<Bill> result = new ArrayList<>();
        for (Bill b : bills) {
            if (b.getConsumerNumber().equals(consumerNumber)) {
                result.add(b);
            }
        }
        return result;
    }

    public synchronized Bill findById(String billId) {
        if (billId == null) {
            return null;
        }
        for (Bill b : bills) {
            if (b.getBillId().equals(billId.trim())) {
                return b;
            }
        }
        return null;
    }

    private boolean isUnusualUsage(String consumerNumber, int newUnits) {
        int count = 0;
        int sum = 0;
        for (Bill b : bills) {
            if (b.getConsumerNumber().equals(consumerNumber) && !"CANCELLED".equals(b.getStatus())) {
                sum += b.getUnits();
                count++;
            }
        }
        if (count == 0 || sum == 0) {
            return false;
        }
        BigDecimal avg = BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(count), 4, RoundingMode.HALF_UP);
        BigDecimal threshold = avg.multiply(ALERT_MULTIPLIER);
        return BigDecimal.valueOf(newUnits).compareTo(threshold) > 0;
    }

    private CalculationResult calculateAmount(int totalUnits) {
        int remaining = totalUnits;
        int prevLimit = 0;
        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        List<String> parts = new ArrayList<>();

        for (Tariff slab : tariffs) {
            if (remaining <= 0) {
                break;
            }
            int slabCapacity = slab.isUnlimited() ? remaining : Math.max(0, slab.getSlabLimit() - prevLimit);
            int unitsInSlab = Math.min(remaining, slabCapacity);
            if (unitsInSlab > 0) {
                BigDecimal sub = slab.getRate().multiply(BigDecimal.valueOf(unitsInSlab)).setScale(2, RoundingMode.HALF_UP);
                total = total.add(sub);
                String rangeLabel = slab.isUnlimited()
                        ? (">" + prevLimit)
                        : ((prevLimit + 1) + "-" + slab.getSlabLimit());
                parts.add(rangeLabel + ": " + unitsInSlab + " x " + slab.getRate() + " = " + sub);
                remaining -= unitsInSlab;
            }
            prevLimit = slab.getSlabLimit();
        }
        if (parts.isEmpty()) {
            parts.add("0 units = 0.00");
        }
        return new CalculationResult(total, String.join(" | ", parts));
    }

    private synchronized void saveTariff() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("slab_limit,rate");
        for (Tariff t : tariffs) {
            String limitStr = t.isUnlimited() ? "MAX" : String.valueOf(t.getSlabLimit());
            lines.add(limitStr + "," + t.getRate().toPlainString());
        }
        fileStore.writeLines(TARIFF_FILE, lines);
    }

    private synchronized void saveBills() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("bill_id,consumer_number,month,previous_reading,current_reading,units,rates_breakdown,amount,status,unusual_usage");
        for (Bill b : bills) {
            lines.add(String.join(",",
                    b.getBillId(),
                    b.getConsumerNumber(),
                    b.getMonth(),
                    String.valueOf(b.getPreviousReading()),
                    String.valueOf(b.getCurrentReading()),
                    String.valueOf(b.getUnits()),
                    b.getRatesBreakdown().replace(",", ";"),
                    b.getAmount().toPlainString(),
                    b.getStatus(),
                    String.valueOf(b.isUnusualUsage())));
        }
        fileStore.writeLines(BILLS_FILE, lines);
    }

    private static class CalculationResult {
        final BigDecimal total;
        final String breakdown;

        CalculationResult(BigDecimal total, String breakdown) {
            this.total = total;
            this.breakdown = breakdown;
        }
    }
}
