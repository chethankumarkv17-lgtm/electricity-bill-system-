import com.sun.net.httpserver.HttpServer;
import model.Bill;
import model.Complaint;
import model.Customer;
import service.ActivityLog;
import service.AuthService;
import service.BillingService;
import service.ComplaintService;
import service.CustomerService;
import storage.FileStore;
import web.AdminHandler;
import web.CustomerHandler;
import web.LoginHandler;
import web.WebHelper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Plain-Java test suite (no external libraries) for Electricity Bill Management System.
 */
public class TestRunner {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        Path testRoot = Path.of("test-data");
        deleteDirectoryIfExists(testRoot);

        try {
            testBillingRules(testRoot.resolve("billing").toString());
            testLoginAndLockout(testRoot.resolve("auth").toString());
            testRoleAccessAndHtmlEscaping(testRoot.resolve("web").toString());
            testSavedDataPersistence(testRoot.resolve("persist").toString());
        } finally {
            deleteDirectoryIfExists(testRoot);
        }

        System.out.println();
        System.out.println("========================================");
        System.out.println("TOTAL PASSED: " + passed + " | TOTAL FAILED: " + failed);
        System.out.println("========================================");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testBillingRules(String dataDir) throws IOException {
        System.out.println("--- 1. Billing Rules Tests ---");
        FileStore store = new FileStore(dataDir);
        ActivityLog log = new ActivityLog(store);
        AuthService auth = new AuthService(store, log);
        CustomerService custSvc = new CustomerService(store, auth, log);
        BillingService billSvc = new BillingService(store, custSvc, log);

        check("Reading cannot go down",
                !billSvc.generateBill("admin", "C1001", "2026-09", "200", "150").isSuccess());
        check("Future month rejected",
                !billSvc.generateBill("admin", "C1001", "2099-01", "0", "100").isSuccess());

        CustomerService.ActionResult b1Res = billSvc.generateBill("admin", "C1001", "2026-09", "0", "250");
        check("Three-slab bill generated (250 units)", b1Res.isSuccess());
        Bill b1 = billSvc.findById("B1001");
        check("Three-slab BigDecimal total is 1400.00 (100*4 + 100*6 + 50*8)",
                b1 != null && b1.getAmount().compareTo(new BigDecimal("1400.00")) == 0);

        check("Duplicate active bill in same month rejected",
                !billSvc.generateBill("admin", "C1001", "2026-09", "250", "300").isSuccess());

        check("Tariff update succeeds",
                billSvc.updateTariff("admin", "100", "10.00", "200", "12.00", "15.00").isSuccess());
        check("Old bill B1001 keeps old amount 1400.00 after tariff update",
                billSvc.findById("B1001").getAmount().compareTo(new BigDecimal("1400.00")) == 0);

        CustomerService.ActionResult b2Res = billSvc.generateBill("admin", "C1001", "2026-10", "250", "700");
        check("Second bill B1002 (450 units > 1.5 * 250) generated", b2Res.isSuccess());
        Bill b2 = billSvc.findById("B1002");
        check("Unusual usage alert triggered when >50% above average", b2 != null && b2.isUnusualUsage());

        check("Cancel latest unpaid bill (B1002) succeeds",
                billSvc.cancelLatestUnpaidBill("admin", "C1001").isSuccess());
        check("Cancelled bill B1002 status is CANCELLED",
                "CANCELLED".equals(billSvc.findById("B1002").getStatus()));
        check("Cancelled bill B1002 cannot be paid",
                !billSvc.payBill("C1001", "B1002").isSuccess());

        check("Pay B1001 succeeds", billSvc.payBill("C1001", "B1001").isSuccess());
        check("Paid bill B1001 cannot be paid again", !billSvc.payBill("C1001", "B1001").isSuccess());
        check("Paid bill B1001 cannot be cancelled", !billSvc.cancelLatestUnpaidBill("admin", "C1001").isSuccess());
    }

    private static void testLoginAndLockout(String dataDir) throws IOException {
        System.out.println("--- 2. Login & Lockout Tests ---");
        FileStore store = new FileStore(dataDir);
        ActivityLog log = new ActivityLog(store);
        AuthService auth = new AuthService(store, log);

        auth.createUser("testuser", "CUSTOMER", "secret123");
        AuthService.LoginResult ok = auth.authenticate("testuser", "secret123");
        check("Valid PBKDF2 login succeeds", ok.isSuccess());

        for (int i = 1; i <= 4; i++) {
            AuthService.LoginResult fail = auth.authenticate("testuser", "wrong");
            check("Wrong attempt #" + i + " fails without locking yet",
                    !fail.isSuccess() && !fail.getMessage().contains("locked for 15 minutes"));
        }

        AuthService.LoginResult fifth = auth.authenticate("testuser", "wrong");
        check("5th wrong attempt locks account for 15 minutes",
                !fifth.isSuccess() && fifth.getMessage().contains("locked for 15 minutes"));

        AuthService.LoginResult blocked = auth.authenticate("testuser", "secret123");
        check("Correct password blocked while 15-minute lockout is active",
                !blocked.isSuccess() && blocked.getMessage().contains("Account is locked"));

        check("Admin unlockUser clears 15-minute lockout",
                auth.unlockUser("admin", "testuser").isSuccess()
                        && auth.authenticate("testuser", "secret123").isSuccess());

        check("User changePassword updates password",
                auth.changePassword("testuser", "secret123", "newSecret99").isSuccess()
                        && auth.authenticate("testuser", "newSecret99").isSuccess());

        CustomerService.ActionResult resetRes = auth.resetUserPassword("admin", "testuser");
        String resetPass = resetRes.getMessage().substring(resetRes.getMessage().lastIndexOf(": ") + 2).trim();
        check("Admin resetUserPassword issues working one-time password",
                resetRes.isSuccess() && auth.authenticate("testuser", resetPass).isSuccess());

        AuthService.LoginResult expLogin = auth.authenticate("testuser", resetPass);
        String expToken = expLogin.getSessionToken();
        check("Fresh session token is valid", auth.getUserBySession(expToken) != null);
        auth.expireSessionForTest(expToken);
        check("Expired session token is rejected", auth.getUserBySession(expToken) == null);
    }

    private static void testRoleAccessAndHtmlEscaping(String dataDir) throws Exception {
        System.out.println("--- 3. Role Access, HTML Escaping & Delete Tests ---");
        check("HTML escaping neutralizes <script> tags",
                "&lt;script&gt;alert(1)&lt;/script&gt;".equals(WebHelper.escapeHtml("<script>alert(1)</script>")));

        FileStore store = new FileStore(dataDir);
        boolean traversalBlocked = false;
        try {
            store.readLines("../outside.txt");
        } catch (SecurityException e) {
            traversalBlocked = true;
        }
        check("FileStore blocks path traversal (../outside.txt)", traversalBlocked);
        ActivityLog log = new ActivityLog(store);
        AuthService auth = new AuthService(store, log);
        CustomerService custSvc = new CustomerService(store, auth, log);
        BillingService billSvc = new BillingService(store, custSvc, log);
        ComplaintService cmpSvc = new ComplaintService(store, billSvc, log);

        auth.createUser("admTest", "ADMIN", "admPass1");
        check("Invalid 5-digit phone rejected",
                !custSvc.addCustomer("admTest", "Bob", "12 River Rd", "12345").isSuccess());
        check("CSV newline injection in customer name rejected",
                !custSvc.addCustomer("admTest", "Bob\nEvil", "12 River Rd", "9876543210").isSuccess());

        CustomerService.ActionResult addRes = custSvc.addCustomer("admTest", "<Bob>", "12 River Rd", "9876543210");
        check("Auto-numbered customer C1002 added", addRes.isSuccess() && addRes.getMessage().contains("C1002"));

        int port = 18080;
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        LoginHandler loginHandler = new LoginHandler(auth, custSvc);
        server.createContext("/", loginHandler);
        server.createContext("/login", loginHandler);
        server.createContext("/logout", loginHandler);
        server.createContext("/signup", loginHandler);
        server.createContext("/verify-email", loginHandler);
        server.createContext("/auth/google", loginHandler);
        server.createContext("/change-password", loginHandler);
        server.createContext("/admin", new AdminHandler(auth, custSvc, billSvc, cmpSvc, log));
        server.createContext("/customer", new CustomerHandler(auth, billSvc, cmpSvc));
        server.setExecutor(null);
        server.start();

        try {
            String base = "http://127.0.0.1:" + port;
            HttpClient anonClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
            HttpResponse<String> anonAdmin = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/admin")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Unauthenticated /admin redirects (302)", anonAdmin.statusCode() == 302);

            HttpClient adminClient = HttpClient.newBuilder()
                    .cookieHandler(new CookieManager())
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpResponse<String> admLogin = postForm(adminClient, base + "/login", "id=admTest&password=admPass1");
            String setCookie = admLogin.headers().firstValue("Set-Cookie").orElse("");
            check("Session cookie has HttpOnly and SameSite=Strict",
                    setCookie.contains("HttpOnly") && setCookie.contains("SameSite=Strict"));
            check("Admin login redirects to /admin", admLogin.statusCode() == 302
                    && "/admin".equals(admLogin.headers().firstValue("Location").orElse("")));

            HttpResponse<String> admDashboard = adminClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/admin")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Admin /admin renders summary cards (200)",
                    admDashboard.statusCode() == 200 && admDashboard.body().contains("Total Collected"));
            check("Security headers present (nosniff, DENY, no-store, CSP)",
                    "nosniff".equals(admDashboard.headers().firstValue("X-Content-Type-Options").orElse(""))
                            && "DENY".equals(admDashboard.headers().firstValue("X-Frame-Options").orElse(""))
                            && "no-store".equals(admDashboard.headers().firstValue("Cache-Control").orElse(""))
                            && admDashboard.headers().firstValue("Content-Security-Policy").isPresent());

            HttpResponse<String> admCustPage = adminClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/admin/customers")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Typed HTML in customer name is escaped in /admin/customers",
                    admCustPage.statusCode() == 200 && admCustPage.body().contains("&lt;Bob&gt;")
                            && !admCustPage.body().contains("<td><Bob></td>"));

            HttpResponse<String> admGetCust = adminClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/customer")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Admin blocked from /customer (403)", admGetCust.statusCode() == 403);

            CustomerService.ActionResult c3Added = custSvc.addCustomer("admTest", "Charlie", "88 Hill St", "9000111222");
            String c3Pass = c3Added.getMessage().substring(c3Added.getMessage().lastIndexOf(": ") + 2).trim();
            HttpClient custClient = HttpClient.newBuilder()
                    .cookieHandler(new CookieManager())
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpResponse<String> custLogin = postForm(custClient, base + "/login", "id=C1003&password=" + c3Pass);
            check("Customer C1003 login redirects to /customer", custLogin.statusCode() == 302
                    && "/customer".equals(custLogin.headers().firstValue("Location").orElse("")));

            HttpResponse<String> custGetAdmin = custClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/admin")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Customer blocked from /admin (403)", custGetAdmin.statusCode() == 403);

            HttpResponse<String> missingCsrf = postForm(adminClient, base + "/admin/customers/add",
                    "name=NoCsrf&address=1+St&phone=9999999999");
            check("POST without CSRF token rejected (403)", missingCsrf.statusCode() == 403);

            HttpResponse<String> oversized = postForm(adminClient, base + "/admin/customers/add",
                    "name=" + "A".repeat(70000));
            check("Oversized POST body rejected cleanly (400)", oversized.statusCode() == 400);

            billSvc.generateBill("admTest", "C1001", "2026-12", "0", "40");
            HttpResponse<String> otherCustBill = custClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/customer/bill?id=B1001")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Customer C1003 cannot view C1001 bill (404)", otherCustBill.statusCode() == 404);

            billSvc.generateBill("admTest", "C1003", "2026-12", "0", "50");
            HttpResponse<String> billPage = custClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/customer/bill?id=B1002")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            String csrfToken = extractCsrf(billPage.body());
            HttpResponse<String> paidWithCsrf = postForm(custClient, base + "/customer/pay",
                    "billId=B1002&csrf=" + csrfToken);
            check("Customer pay with valid CSRF succeeds (200)",
                    paidWithCsrf.statusCode() == 200 && paidWithCsrf.body().contains("Demo payment successful"));

            HttpResponse<String> receiptResp = custClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/customer/receipt?id=B1002")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check("Customer can open printable receipt for PAID bill",
                    receiptResp.statusCode() == 200 && receiptResp.body().contains("Electricity Bill Payment Receipt"));

            check("Deleting customer C1002 succeeds", custSvc.deleteCustomer("admTest", "C1002").isSuccess());
            check("Deleted customer C1002 login is disabled",
                    !auth.authenticate("C1002", "anything").isSuccess());

            AuthService.LoginResult emailSignup = custSvc.registerCustomerWithEmail(
                    "Diana", "diana@example.com", "42 West St", "9888777666", "dianaPass1");
            check("Email sign-up creates customer and logs in", emailSignup.isSuccess());
            check("Login with email works", auth.authenticate("diana@example.com", "dianaPass1").isSuccess());
            check("Duplicate email sign-up rejected",
                    !custSvc.registerCustomerWithEmail("Diana2", "diana@example.com", "43 West St", "9888777665", "dianaPass2").isSuccess());

            HttpClient googleClient = HttpClient.newBuilder()
                    .cookieHandler(new CookieManager())
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpResponse<String> googleLogin = postForm(googleClient, base + "/auth/google",
                    "email=myuser@gmail.com&name=My+Google+User");
            check("Demo Google sign-in redirects to /customer", googleLogin.statusCode() == 302
                    && "/customer".equals(googleLogin.headers().firstValue("Location").orElse("")));
            check("Google user persisted with email", auth.findByEmail("myuser@gmail.com") != null);

            auth.createUser("admEmail", "ADMIN", "admSecret1", "adm@example.com");
            check("Admin blocked from Demo Google Sign-In",
                    !custSvc.loginOrRegisterGoogleDemo("Admin", "adm@example.com", "", "").isSuccess());
        } finally {
            server.stop(0);
        }
    }

    private static void testSavedDataPersistence(String dataDir) throws IOException {
        System.out.println("--- 4. Saved Data Persistence Tests ---");
        FileStore store1 = new FileStore(dataDir);
        ActivityLog log1 = new ActivityLog(store1);
        AuthService auth1 = new AuthService(store1, log1);
        CustomerService cust1 = new CustomerService(store1, auth1, log1);
        BillingService bill1 = new BillingService(store1, cust1, log1);
        ComplaintService cmp1 = new ComplaintService(store1, bill1, log1);

        CustomerService.ActionResult added = cust1.addCustomer("admin", "Sara", "55 Lake View", "9111222333");
        String saraPass = added.getMessage().substring(added.getMessage().lastIndexOf(": ") + 2).trim();
        bill1.generateBill("admin", "C1002", "2026-12", "10", "110");
        cmp1.raiseComplaint("C1002", "B1001", "Meter glass cracked");
        cmp1.resolveComplaint("admin", "CMP1", "Technician assigned");

        // Reload all services fresh from disk
        FileStore store2 = new FileStore(dataDir);
        ActivityLog log2 = new ActivityLog(store2);
        AuthService auth2 = new AuthService(store2, log2);
        CustomerService cust2 = new CustomerService(store2, auth2, log2);
        BillingService bill2 = new BillingService(store2, cust2, log2);
        ComplaintService cmp2 = new ComplaintService(store2, bill2, log2);

        Customer reloadedCust = cust2.findByConsumerNumber("C1002");
        check("Customer C1002 persisted on disk", reloadedCust != null && "Sara".equals(reloadedCust.getName()));
        check("Customer C1002 login works after reload", auth2.authenticate("C1002", saraPass).isSuccess());

        Bill reloadedBill = bill2.findById("B1001");
        check("Bill B1001 persisted on disk (400.00)",
                reloadedBill != null && reloadedBill.getAmount().compareTo(new BigDecimal("400.00")) == 0);

        List<Complaint> reloadedCmps = cmp2.getComplaintsForCustomer("C1002");
        check("Complaint CMP1 and admin reply persisted on disk",
                reloadedCmps.size() == 1 && "Technician assigned".equals(reloadedCmps.get(0).getReply()));

        List<String> logLines = log2.getRecentLogs(50);
        boolean containsPassword = logLines.stream().anyMatch(l -> l.contains(saraPass));
        check("Activity log records entries without passwords", !logLines.isEmpty() && !containsPassword);
    }

    private static String extractCsrf(String html) {
        String marker = "name='csrf' value='";
        int idx = html.indexOf(marker);
        if (idx < 0) {
            return "";
        }
        int start = idx + marker.length();
        int end = html.indexOf("'", start);
        return end > start ? html.substring(start, end) : "";
    }

    private static HttpResponse<String> postForm(HttpClient client, String url, String formBody) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
                .build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failed++;
            System.out.println("[FAIL] " + name);
        }
    }

    private static void deleteDirectoryIfExists(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        }
    }
}
