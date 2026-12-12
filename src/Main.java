import com.sun.net.httpserver.HttpServer;
import service.ActivityLog;
import service.AuthService;
import service.BillingService;
import service.ComplaintService;
import service.CustomerService;
import storage.FileStore;
import web.AdminHandler;
import web.CustomerHandler;
import web.LoginHandler;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;

/**
 * Entry point for the Electricity Bill Management System web server.
 */
public class Main {
    public static void main(String[] args) throws IOException {
        String host = envOrDefault("HOST", "127.0.0.1");
        int port = envIntOrDefault("PORT", 8080);
        String dataDir = envOrDefault("DATA_DIR", "data");
        boolean cookieSecure = Boolean.parseBoolean(envOrDefault("COOKIE_SECURE", "false"));
        boolean enableDemoGoogle = Boolean.parseBoolean(envOrDefault("ENABLE_DEMO_GOOGLE", "true"));
        boolean enableDemoEmail = Boolean.parseBoolean(envOrDefault("ENABLE_DEMO_EMAIL", "true"));

        FileStore fileStore = new FileStore(dataDir);
        ActivityLog activityLog = new ActivityLog(fileStore);
        AuthService authService = new AuthService(fileStore, activityLog);
        CustomerService customerService = new CustomerService(fileStore, authService, activityLog);
        BillingService billingService = new BillingService(fileStore, customerService, activityLog);
        ComplaintService complaintService = new ComplaintService(fileStore, billingService, activityLog);

        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName(host), port), 0);
        LoginHandler loginHandler = new LoginHandler(
                authService, customerService, cookieSecure, enableDemoGoogle, enableDemoEmail);
        server.createContext("/", loginHandler);
        server.createContext("/login", loginHandler);
        server.createContext("/logout", loginHandler);
        server.createContext("/signup", loginHandler);
        server.createContext("/verify-email", loginHandler);
        server.createContext("/auth/google", loginHandler);
        server.createContext("/change-password", loginHandler);
        server.createContext("/admin", new AdminHandler(authService, customerService, billingService, complaintService, activityLog));
        server.createContext("/customer", new CustomerHandler(authService, billingService, complaintService));
        server.setExecutor(null);

        server.start();
        System.out.println("Server started at http://" + host + ":" + port);
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }

    private static int envIntOrDefault(String key, int fallback) {
        String val = System.getenv(key);
        if (val == null || val.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
