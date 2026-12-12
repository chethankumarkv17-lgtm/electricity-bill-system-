package service;

import model.Customer;
import storage.FileStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Manages customer records in customers.csv with auto consumer numbers, validation, search, and login disabling.
 */
public class CustomerService {
    private static final String CUSTOMERS_FILE = "customers.csv";

    private final FileStore fileStore;
    private final AuthService authService;
    private final ActivityLog activityLog;
    private final Map<String, Customer> customers = new LinkedHashMap<>();
    private int nextConsumerSeq = 1002;

    public CustomerService(FileStore fileStore, AuthService authService, ActivityLog activityLog) throws IOException {
        this.fileStore = fileStore;
        this.authService = authService;
        this.activityLog = activityLog;
        loadOrSeedCustomers();
    }

    private void loadOrSeedCustomers() throws IOException {
        if (!fileStore.exists(CUSTOMERS_FILE)) {
            customers.put("C1001", new Customer("C1001", "Default Customer", "101 Main Street", "9876543210"));
            saveCustomers();
            return;
        }
        List<String> lines = fileStore.readLines(CUSTOMERS_FILE);
        customers.clear();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || (i == 0 && line.startsWith("consumer_number,"))) {
                continue;
            }
            String[] parts = line.split(",", -1);
            if (parts.length < 4) {
                continue;
            }
            String consumerNumber = parts[0].trim();
            String name = parts[1].trim();
            String address = parts[2].trim();
            String phone = parts[3].trim();
            customers.put(consumerNumber, new Customer(consumerNumber, name, address, phone));
            updateSeqFromId(consumerNumber);
        }
    }

    private void updateSeqFromId(String cn) {
        if (cn.startsWith("C")) {
            try {
                int num = Integer.parseInt(cn.substring(1));
                if (num >= nextConsumerSeq) {
                    nextConsumerSeq = num + 1;
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    public synchronized List<Customer> search(String query) {
        if (query == null || query.isBlank()) {
            return new ArrayList<>(customers.values());
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Customer> result = new ArrayList<>();
        for (Customer c : customers.values()) {
            if (c.getConsumerNumber().toLowerCase(Locale.ROOT).contains(q)
                    || c.getName().toLowerCase(Locale.ROOT).contains(q)
                    || c.getAddress().toLowerCase(Locale.ROOT).contains(q)
                    || c.getPhone().toLowerCase(Locale.ROOT).contains(q)) {
                result.add(c);
            }
        }
        return result;
    }

    public synchronized Customer findByConsumerNumber(String consumerNumber) {
        if (consumerNumber == null) {
            return null;
        }
        return customers.get(consumerNumber.trim());
    }

    public synchronized ActionResult addCustomer(String adminId, String name, String address, String phone) throws IOException {
        String validationError = validateFields(name, address, phone);
        if (validationError != null) {
            return ActionResult.error(validationError);
        }

        String cn = "C" + (nextConsumerSeq++);
        while (customers.containsKey(cn) || authService.userExists(cn)) {
            cn = "C" + (nextConsumerSeq++);
        }

        String oneTimePassword = authService.generateInitialPassword(10);
        Customer customer = new Customer(cn, name.trim(), address.trim(), phone.trim());
        customers.put(cn, customer);
        saveCustomers();
        authService.createUser(cn, "CUSTOMER", oneTimePassword);
        activityLog.log(adminId, "CUSTOMER_ADDED (" + cn + ")");
        return ActionResult.ok("Customer '" + cn + "' added. One-time password: " + oneTimePassword);
    }

    public synchronized AuthService.LoginResult registerCustomerWithEmail(String name, String email,
                                                                          String address, String phone,
                                                                          String rawPassword) throws IOException {
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!cleanEmail.matches("[^@\\s,]+@[^@\\s,]+\\.[^@\\s,]+")) {
            return AuthService.LoginResult.failure("Please enter a valid email address.");
        }
        if (authService.emailExists(cleanEmail)) {
            return AuthService.LoginResult.failure("An account with this email already exists.");
        }
        String validationError = validateFields(name, address, phone);
        if (validationError != null) {
            return AuthService.LoginResult.failure(validationError);
        }
        if (rawPassword == null || rawPassword.trim().length() < 6) {
            return AuthService.LoginResult.failure("Password must be at least 6 characters.");
        }

        String cn = allocateNextConsumerNumber();
        Customer customer = new Customer(cn, name.trim(), address.trim(), phone.trim());
        customers.put(cn, customer);
        saveCustomers();
        authService.createUser(cn, "CUSTOMER", rawPassword.trim(), cleanEmail);
        activityLog.log(cn, "CUSTOMER_SIGNUP_EMAIL (" + cn + " / " + cleanEmail + ")");

        model.User user = authService.findByEmail(cleanEmail);
        String token = authService.createSessionForUser(user, "LOGIN_SIGNUP_EMAIL");
        return AuthService.LoginResult.success(user, token);
    }

    public synchronized AuthService.LoginResult loginOrRegisterGoogleDemo(String name, String email,
                                                                          String address, String phone) throws IOException {
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!cleanEmail.matches("[^@\\s,]+@[^@\\s,]+\\.[^@\\s,]+")) {
            return AuthService.LoginResult.failure("Please enter a valid Google email address.");
        }
        model.User existing = authService.findByEmail(cleanEmail);
        if (existing != null) {
            if ("ADMIN".equalsIgnoreCase(existing.getRole())) {
                return AuthService.LoginResult.failure("Admin accounts cannot use Demo Google Sign-In.");
            }
            if (!existing.isActive()) {
                return AuthService.LoginResult.failure("Account has been disabled.");
            }
            if (existing.isLocked(System.currentTimeMillis())) {
                return AuthService.LoginResult.failure("Account is currently locked.");
            }
            String token = authService.createSessionForUser(existing, "LOGIN_GOOGLE_DEMO");
            return AuthService.LoginResult.success(existing, token);
        }

        String cleanName = (name == null || name.isBlank()) ? cleanEmail.substring(0, cleanEmail.indexOf('@')) : name.trim().replace(",", " ").replace("\r", " ").replace("\n", " ");
        String cleanAddr = (address == null || address.isBlank()) ? "Not Provided" : address.trim().replace(",", " ").replace("\r", " ").replace("\n", " ");
        String cleanPhone = (phone != null && phone.trim().matches("\\d{10}")) ? phone.trim() : "0000000000";

        String cn = allocateNextConsumerNumber();
        Customer customer = new Customer(cn, cleanName, cleanAddr, cleanPhone);
        customers.put(cn, customer);
        saveCustomers();
        authService.createUser(cn, "CUSTOMER", authService.generateInitialPassword(16), cleanEmail);
        activityLog.log(cn, "CUSTOMER_SIGNUP_GOOGLE_DEMO (" + cn + " / " + cleanEmail + ")");

        model.User user = authService.findByEmail(cleanEmail);
        String token = authService.createSessionForUser(user, "LOGIN_GOOGLE_DEMO");
        return AuthService.LoginResult.success(user, token);
    }

    private String allocateNextConsumerNumber() {
        String cn = "C" + (nextConsumerSeq++);
        while (customers.containsKey(cn) || authService.userExists(cn)) {
            cn = "C" + (nextConsumerSeq++);
        }
        return cn;
    }

    public synchronized ActionResult updateCustomer(String adminId, String consumerNumber,
                                                     String name, String address, String phone) throws IOException {
        String cn = consumerNumber == null ? "" : consumerNumber.trim();
        Customer existing = customers.get(cn);
        if (existing == null) {
            return ActionResult.error("Customer '" + cn + "' not found.");
        }
        String validationError = validateFields(name, address, phone);
        if (validationError != null) {
            return ActionResult.error(validationError);
        }

        existing.setName(name.trim());
        existing.setAddress(address.trim());
        existing.setPhone(phone.trim());
        saveCustomers();
        activityLog.log(adminId, "CUSTOMER_UPDATED (" + cn + ")");
        return ActionResult.ok("Customer '" + cn + "' updated.");
    }

    public synchronized ActionResult deleteCustomer(String adminId, String consumerNumber) throws IOException {
        String cn = consumerNumber == null ? "" : consumerNumber.trim();
        Customer removed = customers.remove(cn);
        if (removed == null) {
            return ActionResult.error("Customer '" + cn + "' not found.");
        }
        saveCustomers();
        authService.disableUser(cn);
        activityLog.log(adminId, "CUSTOMER_DELETED (" + cn + ", login disabled)");
        return ActionResult.ok("Customer '" + cn + "' deleted and their login has been disabled.");
    }

    private String validateFields(String name, String address, String phone) {
        String n = name == null ? "" : name.trim();
        String a = address == null ? "" : address.trim();
        String p = phone == null ? "" : phone.trim();

        if (n.isEmpty() || n.contains(",") || n.contains("\n") || n.contains("\r")) {
            return "Name is required and cannot contain commas or line breaks.";
        }
        if (a.isEmpty() || a.contains(",") || a.contains("\n") || a.contains("\r")) {
            return "Address is required and cannot contain commas or line breaks.";
        }
        if (!p.matches("\\d{10}")) {
            return "Phone number must be exactly 10 digits.";
        }
        return null;
    }

    private synchronized void saveCustomers() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("consumer_number,name,address,phone");
        for (Customer c : customers.values()) {
            lines.add(String.join(",",
                    c.getConsumerNumber(),
                    c.getName(),
                    c.getAddress(),
                    c.getPhone()));
        }
        fileStore.writeLines(CUSTOMERS_FILE, lines);
    }

    public static class ActionResult {
        private final boolean success;
        private final String message;

        private ActionResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }

        public static ActionResult ok(String message) {
            return new ActionResult(true, message);
        }

        public static ActionResult error(String message) {
            return new ActionResult(false, message);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }
    }
}
