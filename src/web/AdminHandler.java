package web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import model.Bill;
import model.Complaint;
import model.Customer;
import model.Tariff;
import model.User;
import service.ActivityLog;
import service.AuthService;
import service.BillingService;
import service.ComplaintService;
import service.CustomerService;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Handles Admin pages (/admin, /admin/customers, /admin/bills, /admin/tariff, /admin/complaints, /admin/logs).
 */
public class AdminHandler implements HttpHandler {
    private final AuthService authService;
    private final CustomerService customerService;
    private final BillingService billingService;
    private final ComplaintService complaintService;
    private final ActivityLog activityLog;

    public AdminHandler(AuthService authService, CustomerService customerService,
                        BillingService billingService, ComplaintService complaintService,
                        ActivityLog activityLog) {
        this.authService = authService;
        this.customerService = customerService;
        this.billingService = billingService;
        this.complaintService = complaintService;
        this.activityLog = activityLog;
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
                System.err.println("AdminHandler I/O error: " + e.getMessage());
                WebHelper.sendErrorPage(exchange, 500, "500 - Server Error", "An unexpected error occurred.");
            }
        } catch (Exception e) {
            System.err.println("AdminHandler error: " + e.getMessage());
            WebHelper.sendErrorPage(exchange, 500, "500 - Server Error", "An unexpected error occurred.");
        }
    }

    private void handleInternal(HttpExchange exchange) throws IOException {
        User user = WebHelper.getAuthenticatedUser(exchange, authService);
        if (user == null) {
            WebHelper.redirect(exchange, "/login");
            return;
        }
        if (!"ADMIN".equals(user.getRole())) {
            WebHelper.sendHtml(exchange, 403, WebHelper.pageLayout("Access Denied",
                    "<div class='container'><h2>403 - Access Denied</h2><p>Admin role required.</p><a href='/customer'>Back to Customer Home</a></div>"));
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
            handlePost(exchange, user, path, form);
            return;
        }

        if ("/admin".equals(path) && "GET".equalsIgnoreCase(method)) {
            showDashboard(exchange, user);
        } else if ("/admin/customers".equals(path) && "GET".equalsIgnoreCase(method)) {
            Map<String, String> query = WebHelper.parseQueryParams(exchange);
            showCustomersPage(exchange, user, query.get("q"), query.get("edit"), null, true);
        } else if ("/admin/bills".equals(path) && "GET".equalsIgnoreCase(method)) {
            showBillsPage(exchange, user, null, true);
        } else if ("/admin/tariff".equals(path) && "GET".equalsIgnoreCase(method)) {
            showTariffPage(exchange, user, null, true);
        } else if ("/admin/complaints".equals(path) && "GET".equalsIgnoreCase(method)) {
            showComplaintsPage(exchange, user, null, true);
        } else if ("/admin/logs".equals(path) && "GET".equalsIgnoreCase(method)) {
            showLogsPage(exchange, user);
        } else {
            WebHelper.sendErrorPage(exchange, 404, "404 - Page Not Found", "Admin page not found.");
        }
    }

    private void handlePost(HttpExchange exchange, User user, String path, Map<String, String> form) throws IOException {
        if ("/admin/customers/add".equals(path)) {
            CustomerService.ActionResult res = customerService.addCustomer(
                    user.getId(), form.get("name"), form.get("address"), form.get("phone"));
            showCustomersPage(exchange, user, null, null, res.getMessage(), res.isSuccess());
        } else if ("/admin/customers/edit".equals(path)) {
            CustomerService.ActionResult res = customerService.updateCustomer(
                    user.getId(), form.get("consumerNumber"), form.get("name"),
                    form.get("address"), form.get("phone"));
            String editParam = res.isSuccess() ? null : form.get("consumerNumber");
            showCustomersPage(exchange, user, null, editParam, res.getMessage(), res.isSuccess());
        } else if ("/admin/customers/delete".equals(path)) {
            CustomerService.ActionResult res = customerService.deleteCustomer(user.getId(), form.get("consumerNumber"));
            showCustomersPage(exchange, user, null, null, res.getMessage(), res.isSuccess());
        } else if ("/admin/customers/unlock".equals(path)) {
            CustomerService.ActionResult res = authService.unlockUser(user.getId(), form.get("consumerNumber"));
            showCustomersPage(exchange, user, null, null, res.getMessage(), res.isSuccess());
        } else if ("/admin/customers/reset-password".equals(path)) {
            CustomerService.ActionResult res = authService.resetUserPassword(user.getId(), form.get("consumerNumber"));
            showCustomersPage(exchange, user, null, null, res.getMessage(), res.isSuccess());
        } else if ("/admin/bills/generate".equals(path)) {
            CustomerService.ActionResult res = billingService.generateBill(
                    user.getId(), form.get("consumerNumber"), form.get("month"),
                    form.get("previousReading"), form.get("currentReading"));
            showBillsPage(exchange, user, res.getMessage(), res.isSuccess());
        } else if ("/admin/bills/cancel".equals(path)) {
            CustomerService.ActionResult res = billingService.cancelLatestUnpaidBill(
                    user.getId(), form.get("consumerNumber"));
            showBillsPage(exchange, user, res.getMessage(), res.isSuccess());
        } else if ("/admin/tariff".equals(path)) {
            CustomerService.ActionResult res = billingService.updateTariff(
                    user.getId(), form.get("limit1"), form.get("rate1"),
                    form.get("limit2"), form.get("rate2"), form.get("rate3"));
            showTariffPage(exchange, user, res.getMessage(), res.isSuccess());
        } else if ("/admin/complaints/resolve".equals(path)) {
            CustomerService.ActionResult res = complaintService.resolveComplaint(
                    user.getId(), form.get("complaintId"), form.get("reply"));
            showComplaintsPage(exchange, user, res.getMessage(), res.isSuccess());
        } else {
            WebHelper.sendErrorPage(exchange, 404, "404 - Page Not Found", "Admin endpoint not found.");
        }
    }

    private String adminTopbar(String title, User user) {
        return """
                <div class="topbar">
                    <h1>&#9889; %s (%s)</h1>
                    <div class="topbar-actions">
                        <a href="/admin">Dashboard</a>
                        <a href="/change-password">Change Password</a>
                        <a href="/logout" class="btn-logout">Logout</a>
                    </div>
                </div>
                <div class="subnav">
                    <a href="/admin">Overview</a>
                    <a href="/admin/customers">Customers</a>
                    <a href="/admin/bills">Bills &amp; Readings</a>
                    <a href="/admin/tariff">Tariff Slabs</a>
                    <a href="/admin/complaints">Complaints</a>
                    <a href="/admin/logs">Activity Log</a>
                </div>
                """.formatted(WebHelper.escapeHtml(title), WebHelper.escapeHtml(user.getId()));
    }

    private void showDashboard(HttpExchange exchange, User user) throws IOException {
        int totalCustomers = customerService.search(null).size();
        int unpaidCount = 0;
        int paidCount = 0;
        java.math.BigDecimal collected = java.math.BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        for (Bill b : billingService.getAllBills()) {
            if ("UNPAID".equals(b.getStatus())) {
                unpaidCount++;
            } else if ("PAID".equals(b.getStatus())) {
                paidCount++;
                collected = collected.add(b.getAmount());
            }
        }
        int openComplaints = 0;
        for (Complaint c : complaintService.getAllComplaints()) {
            if ("OPEN".equals(c.getStatus())) {
                openComplaints++;
            }
        }

        String body = """
                %s
                <div class="container">
                    <h2>Welcome, %s</h2>
                    <div class="cards" style="margin-bottom: 18px;">
                        <div class="card"><h3>Customers</h3><p class="stat-val">%d</p></div>
                        <div class="card"><h3>Unpaid / Paid Bills</h3><p class="stat-val">%d / %d</p></div>
                        <div class="card"><h3>Total Collected</h3><p class="stat-val">%s</p></div>
                        <div class="card"><h3>Open Complaints</h3><p class="stat-val">%d</p></div>
                    </div>
                    <div class="cards">
                        <div class="card">
                            <h3><a href="/admin/customers">Customers &rarr;</a></h3>
                            <p>Add, edit, delete, unlock, and search customers.</p>
                        </div>
                        <div class="card">
                            <h3><a href="/admin/bills">Bills &amp; Readings &rarr;</a></h3>
                            <p>Generate bills, view usage alerts, and cancel latest unpaid bill.</p>
                        </div>
                        <div class="card">
                            <h3><a href="/admin/tariff">Tariff Slabs &rarr;</a></h3>
                            <p>Configure three-slab rates (old bills keep old rates).</p>
                        </div>
                        <div class="card">
                            <h3><a href="/admin/complaints">Complaints &rarr;</a></h3>
                            <p>Review and resolve customer complaints.</p>
                        </div>
                        <div class="card">
                            <h3><a href="/admin/logs">Activity Log &rarr;</a></h3>
                            <p>Inspect full system audit trail.</p>
                        </div>
                    </div>
                    <h3 style="margin-top: 28px;">Recent Activity Log</h3>
                    %s
                </div>
                """.formatted(
                adminTopbar("Admin Dashboard", user),
                WebHelper.escapeHtml(user.getId()),
                totalCustomers,
                unpaidCount,
                paidCount,
                collected.toPlainString(),
                openComplaints,
                buildLogTable(10)
        );
        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Admin Dashboard", body));
    }

    private void showCustomersPage(HttpExchange exchange, User user, String searchQuery,
                                   String editConsumer, String message, boolean isSuccess) throws IOException {
        String alertHtml = alertBanner(message, isSuccess);
        String csrf = WebHelper.csrfInput(exchange, authService);
        Customer editing = (editConsumer != null && !editConsumer.isBlank())
                ? customerService.findByConsumerNumber(editConsumer)
                : null;

        String formSection;
        if (editing != null) {
            formSection = """
                    <h3>Edit Customer: %s</h3>
                    <form method="POST" action="/admin/customers/edit">
                        %s
                        <input type="hidden" name="consumerNumber" value="%s">
                        <label>Name</label>
                        <input type="text" name="name" required value="%s">
                        <label>Address</label>
                        <input type="text" name="address" required value="%s">
                        <label>10-Digit Phone</label>
                        <input type="text" name="phone" required pattern="\\d{10}" value="%s">
                        <button type="submit">Save Changes</button>
                        <a href="/admin/customers" style="margin-left: 12px; color: #555;">Cancel</a>
                    </form>
                    """.formatted(
                    WebHelper.escapeHtml(editing.getConsumerNumber()),
                    csrf,
                    WebHelper.escapeHtml(editing.getConsumerNumber()),
                    WebHelper.escapeHtml(editing.getName()),
                    WebHelper.escapeHtml(editing.getAddress()),
                    WebHelper.escapeHtml(editing.getPhone())
            );
        } else {
            formSection = """
                    <h3>Add New Customer</h3>
                    <form method="POST" action="/admin/customers/add">
                        %s
                        <label>Name</label>
                        <input type="text" name="name" required placeholder="Full name">
                        <label>Address</label>
                        <input type="text" name="address" required placeholder="Street address">
                        <label>10-Digit Phone</label>
                        <input type="text" name="phone" required pattern="\\d{10}" placeholder="10 digits e.g. 9876543210">
                        <button type="submit">Add Customer (Auto Consumer # &amp; One-Time Password)</button>
                    </form>
                    """.formatted(csrf);
        }

        List<Customer> list = customerService.search(searchQuery);
        StringBuilder rows = new StringBuilder();
        for (Customer c : list) {
            String cnEsc = WebHelper.escapeHtml(c.getConsumerNumber());
            String cnUrl = WebHelper.escapeHtml(WebHelper.urlEncode(c.getConsumerNumber()));
            rows.append("<tr>")
                    .append("<td>").append(cnEsc).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getName())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getAddress())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getPhone())).append("</td>")
                    .append("<td>")
                    .append("<a href='/admin/customers?edit=").append(cnUrl).append("'>Edit</a> ")
                    .append("<form method='POST' action='/admin/customers/unlock' style='display:inline; margin-left:6px;'>")
                    .append(csrf)
                    .append("<input type='hidden' name='consumerNumber' value='").append(cnEsc).append("'>")
                    .append("<button type='submit' style='margin-top:0; padding:4px 8px; background:#27ae60; font-size:12px;'>Unlock</button>")
                    .append("</form>")
                    .append("<form method='POST' action='/admin/customers/reset-password' style='display:inline; margin-left:6px;'>")
                    .append(csrf)
                    .append("<input type='hidden' name='consumerNumber' value='").append(cnEsc).append("'>")
                    .append("<button type='submit' style='margin-top:0; padding:4px 8px; background:#d35400; font-size:12px;'>Reset PW</button>")
                    .append("</form>")
                    .append("<form method='POST' action='/admin/customers/delete' style='display:inline; margin-left:6px;'>")
                    .append(csrf)
                    .append("<input type='hidden' name='consumerNumber' value='").append(cnEsc).append("'>")
                    .append("<button type='submit' style='margin-top:0; padding:4px 8px; background:#c0392b; font-size:12px;'>Delete</button>")
                    .append("</form>")
                    .append("</td>")
                    .append("</tr>");
        }
        if (list.isEmpty()) {
            rows.append("<tr><td colspan='5'>No customers found.</td></tr>");
        }

        String qEsc = searchQuery == null ? "" : WebHelper.escapeHtml(searchQuery);
        String body = """
                %s
                <div class="container">
                    <h2>Customers</h2>
                    %s
                    %s
                    <hr style="margin: 28px 0; border: none; border-top: 1px solid #ddd;">
                    <h3>Search &amp; Customer List</h3>
                    <form method="GET" action="/admin/customers" style="display:flex; gap:10px; align-items:center;">
                        <input type="text" name="q" value="%s" placeholder="Search by consumer #, name, address, or phone" style="margin-top:0;">
                        <button type="submit" style="margin-top:0;">Search</button>
                        <a href="/admin/customers" style="color:#555; white-space:nowrap;">Reset</a>
                    </form>
                    <div class="table-wrap"><table>
                        <thead>
                            <tr><th>Consumer #</th><th>Name</th><th>Address</th><th>Phone</th><th>Actions</th></tr>
                        </thead>
                        <tbody>%s</tbody>
                    </table></div>
                </div>
                """.formatted(adminTopbar("Customer Management", user), alertHtml, formSection, qEsc, rows.toString());

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Customer Management", body));
    }

    private void showBillsPage(HttpExchange exchange, User user, String message, boolean isSuccess) throws IOException {
        String csrf = WebHelper.csrfInput(exchange, authService);
        StringBuilder customerOptions = new StringBuilder();
        for (Customer c : customerService.search(null)) {
            String cn = WebHelper.escapeHtml(c.getConsumerNumber());
            customerOptions.append("<option value='").append(cn).append("'>")
                    .append(cn).append(" - ").append(WebHelper.escapeHtml(c.getName()))
                    .append("</option>");
        }

        StringBuilder billRows = new StringBuilder();
        List<Bill> allBills = billingService.getAllBills();
        for (int i = allBills.size() - 1; i >= 0; i--) {
            Bill b = allBills.get(i);
            String alertTag = b.isUnusualUsage() ? " <span class='badge badge-danger'>HIGH USAGE</span>" : "";
            billRows.append("<tr>")
                    .append("<td><strong>").append(WebHelper.escapeHtml(b.getBillId())).append("</strong></td>")
                    .append("<td>").append(WebHelper.escapeHtml(b.getConsumerNumber())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(b.getMonth())).append("</td>")
                    .append("<td>").append(b.getPreviousReading()).append(" &rarr; ").append(b.getCurrentReading())
                    .append(" (").append(b.getUnits()).append(" u)").append(alertTag).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(b.getRatesBreakdown())).append("</td>")
                    .append("<td><strong>").append(b.getAmount().toPlainString()).append("</strong></td>")
                    .append("<td>").append(WebHelper.statusBadge(b.getStatus())).append("</td>")
                    .append("</tr>");
        }
        if (allBills.isEmpty()) {
            billRows.append("<tr><td colspan='7'>No bills generated yet.</td></tr>");
        }

        String body = """
                %s
                <div class="container">
                    <h2>Generate Bill &amp; Manage Bills</h2>
                    %s
                    <form method="POST" action="/admin/bills/generate">
                        %s
                        <label>Customer</label>
                        <select name="consumerNumber" required>%s</select>
                        <label>Billing Month (YYYY-MM)</label>
                        <input type="text" name="month" required placeholder="e.g. 2026-12" pattern="\\d{4}-\\d{2}">
                        <label>Previous Meter Reading</label>
                        <input type="number" name="previousReading" required min="0">
                        <label>Current Meter Reading</label>
                        <input type="number" name="currentReading" required min="0">
                        <button type="submit">Generate Bill</button>
                    </form>

                    <hr style="margin: 28px 0; border: none; border-top: 1px solid #ddd;">
                    <h3>Cancel Latest Unpaid Bill</h3>
                    <form method="POST" action="/admin/bills/cancel" style="display:flex; gap:10px; align-items:center;">
                        %s
                        <select name="consumerNumber" required style="margin-top:0;">%s</select>
                        <button type="submit" style="margin-top:0; background:#c0392b; white-space:nowrap;">Cancel Latest Unpaid</button>
                    </form>

                    <h3 style="margin-top: 28px;">All Bills</h3>
                    <div class="table-wrap"><table>
                        <thead>
                            <tr><th>Bill ID</th><th>Consumer #</th><th>Month</th><th>Readings / Units</th><th>Slab Breakdown</th><th>Amount</th><th>Status</th></tr>
                        </thead>
                        <tbody>%s</tbody>
                    </table></div>
                </div>
                """.formatted(
                adminTopbar("Bills & Readings", user),
                alertBanner(message, isSuccess),
                csrf,
                customerOptions.toString(),
                csrf,
                customerOptions.toString(),
                billRows.toString()
        );

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Bills & Readings", body));
    }

    private void showTariffPage(HttpExchange exchange, User user, String message, boolean isSuccess) throws IOException {
        List<Tariff> slabs = billingService.getTariffs();
        int limit1 = slabs.size() > 0 ? slabs.get(0).getSlabLimit() : 100;
        String rate1 = slabs.size() > 0 ? slabs.get(0).getRate().toPlainString() : "4.00";
        int limit2 = slabs.size() > 1 ? slabs.get(1).getSlabLimit() : 200;
        String rate2 = slabs.size() > 1 ? slabs.get(1).getRate().toPlainString() : "6.00";
        String rate3 = slabs.size() > 2 ? slabs.get(2).getRate().toPlainString() : "8.00";

        String body = """
                %s
                <div class="container">
                    <h2>Three-Slab Tariff Configuration</h2>
                    %s
                    <p>Updating rates applies only to newly generated bills. Old bills keep their snapshotted rates.</p>
                    <form method="POST" action="/admin/tariff">
                        %s
                        <label>Slab 1 Upper Limit (Units)</label>
                        <input type="number" name="limit1" required min="1" value="%d">
                        <label>Slab 1 Rate (per unit)</label>
                        <input type="text" name="rate1" required value="%s">

                        <label>Slab 2 Upper Limit (Units)</label>
                        <input type="number" name="limit2" required min="2" value="%d">
                        <label>Slab 2 Rate (per unit)</label>
                        <input type="text" name="rate2" required value="%s">

                        <label>Slab 3 Rate (Above Slab 2 Limit, per unit)</label>
                        <input type="text" name="rate3" required value="%s">

                        <button type="submit">Save Tariff Slabs</button>
                    </form>
                </div>
                """.formatted(
                adminTopbar("Tariff Slabs", user),
                alertBanner(message, isSuccess),
                WebHelper.csrfInput(exchange, authService),
                limit1, WebHelper.escapeHtml(rate1),
                limit2, WebHelper.escapeHtml(rate2),
                WebHelper.escapeHtml(rate3)
        );

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Tariff Slabs", body));
    }

    private void showComplaintsPage(HttpExchange exchange, User user, String message, boolean isSuccess) throws IOException {
        String csrf = WebHelper.csrfInput(exchange, authService);
        List<Complaint> list = complaintService.getAllComplaints();
        StringBuilder rows = new StringBuilder();
        for (int i = list.size() - 1; i >= 0; i--) {
            Complaint c = list.get(i);
            String action = "OPEN".equals(c.getStatus())
                    ? "<form method='POST' action='/admin/complaints/resolve' style='margin:0; display:flex; gap:6px;'>"
                    + csrf
                    + "<input type='hidden' name='complaintId' value='" + WebHelper.escapeHtml(c.getId()) + "'>"
                    + "<input type='text' name='reply' placeholder='Reply...' style='margin-top:0; padding:4px 6px; font-size:12px;'>"
                    + "<button type='submit' style='margin-top:0; padding:4px 8px; font-size:12px;'>Resolve</button></form>"
                    : WebHelper.escapeHtml(c.getReply());
            rows.append("<tr>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getId())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getBillId())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getConsumerNumber())).append("</td>")
                    .append("<td>").append(WebHelper.escapeHtml(c.getMessage())).append("</td>")
                    .append("<td>").append(WebHelper.statusBadge(c.getStatus())).append("</td>")
                    .append("<td>").append(action).append("</td>")
                    .append("</tr>");
        }
        if (list.isEmpty()) {
            rows.append("<tr><td colspan='6'>No complaints submitted yet.</td></tr>");
        }

        String body = """
                %s
                <div class="container">
                    <h2>Customer Complaints</h2>
                    %s
                    <div class="table-wrap"><table>
                        <thead>
                            <tr><th>ID</th><th>Bill ID</th><th>Consumer #</th><th>Message</th><th>Status</th><th>Reply / Action</th></tr>
                        </thead>
                        <tbody>%s</tbody>
                    </table></div>
                </div>
                """.formatted(adminTopbar("Complaints", user), alertBanner(message, isSuccess), rows.toString());

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Complaints", body));
    }

    private void showLogsPage(HttpExchange exchange, User user) throws IOException {
        String body = """
                %s
                <div class="container">
                    <h2>System Activity Log</h2>
                    %s
                </div>
                """.formatted(adminTopbar("Activity Log", user), buildLogTable(100));
        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Activity Log", body));
    }

    private String buildLogTable(int limit) {
        List<String> recentLogs = activityLog.getRecentLogs(limit);
        StringBuilder logRows = new StringBuilder();
        for (int i = recentLogs.size() - 1; i >= 0; i--) {
            String[] parts = recentLogs.get(i).split(",", 3);
            if (parts.length == 3) {
                logRows.append("<tr><td>")
                        .append(WebHelper.escapeHtml(parts[0]))
                        .append("</td><td>")
                        .append(WebHelper.escapeHtml(parts[1]))
                        .append("</td><td>")
                        .append(WebHelper.escapeHtml(parts[2]))
                        .append("</td></tr>");
            }
        }
        if (logRows.isEmpty()) {
            logRows.append("<tr><td colspan='3'>No activity recorded yet.</td></tr>");
        }
        return "<div class='table-wrap'><table><thead><tr><th>Time</th><th>User</th><th>Action</th></tr></thead><tbody>" + logRows + "</tbody></table></div>";
    }

    private String alertBanner(String message, boolean isSuccess) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String cls = isSuccess ? "alert-info" : "alert-error";
        return "<div class='alert " + cls + "'>" + WebHelper.escapeHtml(message) + "</div>";
    }
}
