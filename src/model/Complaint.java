package model;

/**
 * Represents a customer complaint linked to a bill, with an optional admin reply.
 */
public class Complaint {
    private final String id;
    private final String billId;
    private final String consumerNumber;
    private final String message;
    private String reply;
    private String status; // OPEN, RESOLVED

    public Complaint(String id, String billId, String consumerNumber, String message, String reply, String status) {
        this.id = id;
        this.billId = billId;
        this.consumerNumber = consumerNumber;
        this.message = message;
        this.reply = reply == null ? "" : reply;
        this.status = status;
    }

    public String getId() {
        return id;
    }

    public String getBillId() {
        return billId;
    }

    public String getConsumerNumber() {
        return consumerNumber;
    }

    public String getMessage() {
        return message;
    }

    public String getReply() {
        return reply;
    }

    public void setReply(String reply) {
        this.reply = reply == null ? "" : reply;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
