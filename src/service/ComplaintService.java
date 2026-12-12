package service;

import model.Bill;
import model.Complaint;
import storage.FileStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages customer complaints and admin replies in complaints.csv.
 */
public class ComplaintService {
    private static final String COMPLAINTS_FILE = "complaints.csv";

    private final FileStore fileStore;
    private final BillingService billingService;
    private final ActivityLog activityLog;
    private final List<Complaint> complaints = new ArrayList<>();
    private int nextComplaintId = 1;

    public ComplaintService(FileStore fileStore, BillingService billingService, ActivityLog activityLog) throws IOException {
        this.fileStore = fileStore;
        this.billingService = billingService;
        this.activityLog = activityLog;
        loadComplaints();
    }

    private void loadComplaints() throws IOException {
        complaints.clear();
        if (!fileStore.exists(COMPLAINTS_FILE)) {
            return;
        }
        List<String> lines = fileStore.readLines(COMPLAINTS_FILE);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || (i == 0 && line.startsWith("ID,"))) {
                continue;
            }
            String[] parts = line.split(",", 6);
            if (parts.length < 6) {
                continue;
            }
            String id = parts[0].trim();
            String billId = parts[1].trim();
            String consumerNumber = parts[2].trim();
            String message = parts[3].trim();
            String reply = parts[4].trim();
            String status = parts[5].trim();
            complaints.add(new Complaint(id, billId, consumerNumber, message, reply, status));
            if (id.startsWith("CMP")) {
                try {
                    int n = Integer.parseInt(id.substring(3));
                    if (n >= nextComplaintId) {
                        nextComplaintId = n + 1;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    public synchronized CustomerService.ActionResult raiseComplaint(String customerId, String billId, String message) throws IOException {
        Bill bill = billingService.findById(billId);
        if (bill == null || !bill.getConsumerNumber().equals(customerId)) {
            return CustomerService.ActionResult.error("Invalid bill selected.");
        }
        String msg = message == null ? "" : message.trim().replace(",", ";").replace("\r", " ").replace("\n", " ");
        if (msg.isEmpty()) {
            return CustomerService.ActionResult.error("Complaint message cannot be empty.");
        }

        String id = "CMP" + (nextComplaintId++);
        complaints.add(new Complaint(id, bill.getBillId(), customerId, msg, "", "OPEN"));
        saveComplaints();
        activityLog.log(customerId, "COMPLAINT_RAISED (" + id + " on " + bill.getBillId() + ")");
        return CustomerService.ActionResult.ok("Complaint " + id + " submitted.");
    }

    public synchronized CustomerService.ActionResult resolveComplaint(String adminId, String complaintId, String reply) throws IOException {
        for (Complaint c : complaints) {
            if (c.getId().equals(complaintId)) {
                String cleanReply = reply == null ? "" : reply.trim().replace(",", ";").replace("\r", " ").replace("\n", " ");
                c.setReply(cleanReply.isEmpty() ? "Resolved by admin" : cleanReply);
                c.setStatus("RESOLVED");
                saveComplaints();
                activityLog.log(adminId, "COMPLAINT_RESOLVED (" + c.getId() + ")");
                return CustomerService.ActionResult.ok("Complaint " + c.getId() + " marked as RESOLVED.");
            }
        }
        return CustomerService.ActionResult.error("Complaint not found.");
    }

    public synchronized List<Complaint> getAllComplaints() {
        return new ArrayList<>(complaints);
    }

    public synchronized List<Complaint> getComplaintsForCustomer(String consumerNumber) {
        List<Complaint> result = new ArrayList<>();
        for (Complaint c : complaints) {
            if (c.getConsumerNumber().equals(consumerNumber)) {
                result.add(c);
            }
        }
        return result;
    }

    private synchronized void saveComplaints() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("ID,bill_id,consumer_number,message,reply,status");
        for (Complaint c : complaints) {
            lines.add(String.join(",",
                    c.getId(),
                    c.getBillId(),
                    c.getConsumerNumber(),
                    c.getMessage(),
                    c.getReply(),
                    c.getStatus()));
        }
        fileStore.writeLines(COMPLAINTS_FILE, lines);
    }
}
