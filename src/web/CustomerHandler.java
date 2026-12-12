package web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import model.Bill;
import model.Complaint;
import model.User;
import service.AuthService;
import service.BillingService;
import service.ComplaintService;
import service.CustomerService;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Handles Customer pages (/customer, /customer/bill, /customer/receipt, /customer/pay, /customer/complaint).
 */
public class CustomerHandler implements HttpHandler {
    private final AuthService authService;
    private final BillingService billingService;
    private final ComplaintService complaintService;

    public CustomerHandler(AuthService authService, BillingService billingService, ComplaintService complaintService) {
        this.authService = authService;
        this.billingService = billingService;
        this.complaintService = complaintService;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            handleInternal(exchange);
        } catch (IllegalArgumentException e) {
            WebHelper.sendErrorPage(exchange, 400, "400 - Bad Request", e.getMessage());
        } catch (IOException e) {
            if ("Request body too large".equals(e.getMessage())) {
                WebHelper.sendErrorPage(exchange, 400, "400 - Request Too Large", "Submitted form is too large.");
            } else {
                System.err.println("CustomerHandler I/O error: " + e.getMessage());
                WebHelper.sendErrorPage(exchange, 500, "500 - Server Error", "An unexpected error occurred.");
            }
        } catch (Exception e) {
            System.err.println("CustomerHandler error: " + e.getMessage());
            WebHelper.sendErrorPage(exchange, 500, "500 - Server Error", "An unexpected error occurred.");
        }
    }

    private void handleInternal(HttpExchange exchange) throws IOException {
        User user = WebHelper.getAuthenticatedUser(exchange, authService);
        if (user == null) {
            WebHelper.redirect(exchange, "/login");
            return;
        }
        if (!"CUSTOMER".equals(user.getRole())) {
            WebHelper.sendHtml(exchange, 403, WebHelper.pageLayout("Access Denied",
                    "<div class='container'><h2>403 - Access Denied</h2><p>Customer role required.</p><a href='/admin'>Back to Admin Home</a></div>"));
            return;
        }

        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        if ("POST".equalsIgnoreCase(method)) {
            Map<String, String> form = WebHelper.parseFormBody(exchange);
            if (!WebHelper.isValidCsrf(exchange, authService, form)) {
                WebHelper.sendErrorPage(exchange, 403, "403 - Invalid CSRF Token", "Please reload the page and try again.");
                return;
            }
            if ("/customer/pay".equals(path)) {
                String billId = form.get("billId");
                CustomerService.ActionResult res = billingService.payBill(user.getId(), billId);
                showBillDetails(exchange, user, billId, res.getMessage(), res.isSuccess());
            } else if ("/customer/complaint".equals(path)) {
                String billId = form.get("billId");
                CustomerService.ActionResult res = complaintService.raiseComplaint(user.getId(), billId, form.get("message"));
                showBillDetails(exchange, user, billId, res.getMessage(), res.isSuccess());
            } else {
                WebHelper.sendErrorPage(exchange, 404, "404 - Page Not Found", "Customer endpoint not found.");
            }
            return;
        }

        if ("/customer".equals(path) && "GET".equalsIgnoreCase(method)) {
            showMyBills(exchange, user, null, true);
        } else if ("/customer/bill".equals(path) && "GET".equalsIgnoreCase(method)) {
            Map<String, String> query = WebHelper.parseQueryParams(exchange);
            showBillDetails(exchange, user, query.get("id"), null, true);
        } else if ("/customer/receipt".equals(path) && "GET".equalsIgnoreCase(method)) {
            Map<String, String> query = WebHelper.parseQueryParams(exchange);
            showPrintableReceipt(exchange, user, query.get("id"));
        } else {
            WebHelper.sendErrorPage(exchange, 404, "404 - Page Not Found", "Customer page not found.");
        }
    }

    private void showMyBills(HttpExchange exchange, User user, String message, boolean isSuccess) throws IOException {
        List<Bill> bills = billingService.getBillsForCustomer(user.getId());
        StringBuilder rows = new StringBuilder();
        for (int i = bills.size() - 1; i >= 0; i--) {
            Bill b = bills.get(i);
            String alertTag = b.isUnusualUsage() ? " <span class='badge badge-danger'>Unusual Usage</span>" : "";
            String idUrl = WebHelper.escapeHtml(WebHelper.urlEncode(b.getBillId()));
            rows.append("<tr>")
                    .append("<td><strong>").append(WebHelper.escapeHtml(b.getBillId())).append("</strong></td>")
                    .append("<td>").append(WebHelper.escapeHtml(b.getMonth())).append("</td>")
                    .append("<td>").append(b.getUnits()).append(" units").append(alertTag).append("</td>")
                    .append("<td><strong>").append(b.getAmount().toPlainString()).append("</strong></td>")
                    .append("<td>").append(WebHelper.statusBadge(b.getStatus())).append("</td>")
                    .append("<td><a href='/customer/bill?id=").append(idUrl).append("'>View Details &rarr;</a></td>")
                    .append("</tr>");
        }
        if (bills.isEmpty()) {
            rows.append("<tr><td colspan='6'>No bills available yet.</td></tr>");
        }

        List<Complaint> complaints = complaintService.getComplaintsForCustomer(user.getId());
        StringBuilder cmpRows = new StringBuilder();
        for (int i = complaints.size() - 1; i >= 0; i--) {
            Complaint c = complaints.get(i);
            cmpRows.append("<tr>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getId())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getBillId())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getMessage())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getReply())).append("</td>")
                    .append("<td>").append(WebHelper.statusBadge(c.getStatus())).append("</td>")
                    .append("</tr>");
        }
        if (complaints.isEmpty()) {
            cmpRows.append("<tr><td colspan='5'>No complaints raised.</td></tr>");
        }

        String alertHtml = (message == null || message.isBlank())
                ? ""
                : "<div class='alert " + (isSuccess ? "alert-info" : "alert-error") + "'>" + WebHelper.escapeHtml(message) + "</div>";

        String body = """
                <div class="topbar">
                    <h1>&#9889; Customer Portal (%s)</h1>
                    <div class="topbar-actions">
                        <a href="/change-password">Change Password</a>
                        <a href="/logout" class="btn-logout">Logout</a>
                    </div>
                </div>
                <div class="container">
                    <h2>My Bills</h2>
                    %s
                    <div class="table-wrap"><table>
                        <thead>
                            <tr><th>Bill ID</th><th>Month</th><th>Usage</th><th>Amount</th><th>Status</th><th>Details</th></tr>
                        </thead>
                        <tbody>%s</tbody>
                    </table></div>

                    <h3 style="margin-top: 28px;">My Complaints</h3>
                    <div class="table-wrap"><table>
                        <thead>
                            <tr><th>Complaint ID</th><th>Bill ID</th><th>Message</th><th>Admin Reply</th><th>Status</th></tr>
                        </thead>
                        <tbody>%s</tbody>
                    </table></div>
                </div>
                """.formatted(
                WebHelper.escapeHtml(user.getId()),
                alertHtml,
                rows.toString(),
                cmpRows.toString()
        );

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Customer Portal", body));
    }

    private void showBillDetails(HttpExchange exchange, User user, String billId,
                                 String message, boolean isSuccess) throws IOException {
        Bill bill = billingService.findById(billId);
        if (bill == null || !bill.getConsumerNumber().equals(user.getId())) {
            WebHelper.sendHtml(exchange, 404, WebHelper.pageLayout("Bill Not Found",
                    "<div class='container'><h2>Bill Not Found</h2><a href='/customer'>Back to My Bills</a></div>"));
            return;
        }

        String csrf = WebHelper.csrfInput(exchange, authService);
        String alertHtml = (message == null || message.isBlank())
                ? ""
                : "<div class='alert " + (isSuccess ? "alert-info" : "alert-error") + "'>" + WebHelper.escapeHtml(message) + "</div>";

        String usageWarning = bill.isUnusualUsage()
                ? "<div class='alert alert-error'><strong>Unusual Usage Alert:</strong> This bill's consumption ("
                + bill.getUnits() + " units) is more than 50% above your average usage.</div>"
                : "";

        String paySection;
        if ("UNPAID".equals(bill.getStatus())) {
            paySection = """
                    <form method="POST" action="/customer/pay">
                        %s
                        <input type="hidden" name="billId" value="%s">
                        <button type="submit">Demo Pay (%s)</button>
                    </form>
                    """.formatted(csrf, WebHelper.escapeHtml(bill.getBillId()), bill.getAmount().toPlainString());
        } else {
            String receiptLink = "PAID".equals(bill.getStatus())
                    ? " &nbsp;|&nbsp; <a href='/customer/receipt?id=" + WebHelper.escapeHtml(WebHelper.urlEncode(bill.getBillId())) + "'>Printable Receipt</a>"
                    : "";
            paySection = "<p><strong>Payment Status:</strong> " + WebHelper.statusBadge(bill.getStatus())
                    + " (cannot be paid again)" + receiptLink + "</p>";
        }

        String body = """
                <div class="topbar">
                    <h1>&#9889; Bill Details (%s)</h1>
                    <div class="topbar-actions">
                        <a href="/customer">My Bills</a>
                        <a href="/change-password">Change Password</a>
                        <a href="/logout" class="btn-logout">Logout</a>
                    </div>
                </div>
                <div class="container">
                    <h2>Bill %s (%s)</h2>
                    %s
                    %s
                    <div class="table-wrap"><table>
                        <tr><th>Consumer Number</th><td>%s</td></tr>
                        <tr><th>Previous Reading</th><td>%d</td></tr>
                        <tr><th>Current Reading</th><td>%d</td></tr>
                        <tr><th>Units Consumed</th><td>%d units</td></tr>
                        <tr><th>Bill Explanation (Slab Breakdown)</th><td>%s</td></tr>
                        <tr><th>Total Amount</th><td><strong>%s</strong></td></tr>
                        <tr><th>Status</th><td>%s</td></tr>
                    </table></div>
                    %s
                    <hr style="margin: 28px 0; border: none; border-top: 1px solid #ddd;">
                    <h3>Raise a Complaint</h3>
                    <form method="POST" action="/customer/complaint">
                        %s
                        <input type="hidden" name="billId" value="%s">
                        <label>Describe your issue with this bill</label>
                        <textarea name="message" rows="3" required placeholder="e.g. Meter reading looks too high"></textarea>
                        <button type="submit">Submit Complaint</button>
                    </form>
                </div>
                """.formatted(
                WebHelper.escapeHtml(user.getId()),
                WebHelper.escapeHtml(bill.getBillId()),
                WebHelper.escapeHtml(bill.getMonth()),
                alertHtml,
                usageWarning,
                WebHelper.escapeHtml(bill.getConsumerNumber()),
                bill.getPreviousReading(),
                bill.getCurrentReading(),
                bill.getUnits(),
                WebHelper.escapeHtml(bill.getRatesBreakdown()),
                bill.getAmount().toPlainString(),
                WebHelper.statusBadge(bill.getStatus()),
                paySection,
                csrf,
                WebHelper.escapeHtml(bill.getBillId())
        );

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Bill Details", body));
    }

    private void showPrintableReceipt(HttpExchange exchange, User user, String billId) throws IOException {
        Bill bill = billingService.findById(billId);
        if (bill == null || !bill.getConsumerNumber().equals(user.getId()) || !"PAID".equals(bill.getStatus())) {
            WebHelper.sendHtml(exchange, 404, WebHelper.pageLayout("Receipt Not Available",
                    "<div class='container'><h2>Printable Receipt Not Available</h2><p>Receipt is only available for your PAID bills.</p><a href='/customer'>Back to My Bills</a></div>"));
            return;
        }

        String body = """
                <div class="topbar">
                    <h1>&#9889; Payment Receipt (%s)</h1>
                    <div class="topbar-actions">
                        <a href="/customer/bill?id=%s">Back to Bill</a>
                        <a href="/logout" class="btn-logout">Logout</a>
                    </div>
                </div>
                <div class="container">
                    <h2>Electricity Bill Payment Receipt</h2>
                    <p><strong>Receipt / Bill ID:</strong> %s</p>
                    <p><strong>Consumer Number:</strong> %s</p>
                    <p><strong>Billing Month:</strong> %s</p>
                    <div class="table-wrap"><table>
                        <tr><th>Previous Reading</th><td>%d</td></tr>
                        <tr><th>Current Reading</th><td>%d</td></tr>
                        <tr><th>Units Consumed</th><td>%d units</td></tr>
                        <tr><th>Slab Calculation</th><td>%s</td></tr>
                        <tr><th>Amount Paid (Demo)</th><td><strong>%s</strong></td></tr>
                        <tr><th>Status</th><td>%s</td></tr>
                    </table></div>
                    <div class="no-print" style="margin-top: 20px;">
                        <button type="button" onclick="window.print()">Print / Save PDF</button>
                    </div>
                </div>
                """.formatted(
                WebHelper.escapeHtml(user.getId()),
                WebHelper.escapeHtml(WebHelper.urlEncode(bill.getBillId())),
                WebHelper.escapeHtml(bill.getBillId()),
                WebHelper.escapeHtml(bill.getConsumerNumber()),
                WebHelper.escapeHtml(bill.getMonth()),
                bill.getPreviousReading(),
                bill.getCurrentReading(),
                bill.getUnits(),
                WebHelper.escapeHtml(bill.getRatesBreakdown()),
                bill.getAmount().toPlainString(),
                WebHelper.statusBadge(bill.getStatus())
        );

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Receipt - " + bill.getBillId(), body));
    }
}
