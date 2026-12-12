package service;

import model.Admin;
import model.Customer;
import model.User;
import storage.FileStore;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles PBKDF2 password hashing, user authentication, 15-minute lockout, and sessions.
 */
public class AuthService {
    private static final String USERS_FILE = "users.csv";
    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final long LOCKOUT_DURATION_MILLIS = 15L * 60L * 1000L;
    public static final long SESSION_TTL_MILLIS = 30L * 60L * 1000L;
    private static final int MAX_IP_FAILED_ATTEMPTS = 15;
    private static final long IP_WINDOW_MILLIS = 5L * 60L * 1000L;
    private static final int PBKDF2_ITERATIONS = 65536;
    private static final int PBKDF2_KEY_BITS = 256;
    private static final String PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

    private final FileStore fileStore;
    private final ActivityLog activityLog;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, User> users = new LinkedHashMap<>();
    private final Map<String, SessionData> sessions = new ConcurrentHashMap<>();
    private final Map<String, IpThrottle> ipThrottles = new ConcurrentHashMap<>();

    public AuthService(FileStore fileStore, ActivityLog activityLog) throws IOException {
        this.fileStore = fileStore;
        this.activityLog = activityLog;
        loadOrSeedUsers();
    }

    private void loadOrSeedUsers() throws IOException {
        if (!fileStore.exists(USERS_FILE)) {
            seedDefaultUsers();
            return;
        }
        List<String> lines = fileStore.readLines(USERS_FILE);
        users.clear();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || (i == 0 && line.startsWith("ID,"))) {
                continue;
            }
            String[] parts = line.split(",", -1);
            if (parts.length < 5) {
                continue;
            }
            String id = parts[0].trim();
            String role = parts[1].trim().toUpperCase();
            String salt = parts[2].trim();
            String hash = parts[3].trim();
            int failed = parseIntSafe(parts[4].trim());
            long lockedUntil = parts.length >= 6 ? parseLongSafe(parts[5].trim()) : 0L;
            boolean active = parts.length < 7 || Boolean.parseBoolean(parts[6].trim());
            String email = parts.length >= 8 ? parts[7].trim() : "";

            User user = "ADMIN".equals(role)
                    ? new Admin(id, salt, hash, failed, lockedUntil, active, email)
                    : new Customer(id, salt, hash, failed, lockedUntil, active, email);
            users.put(id, user);
        }
    }

    private void seedDefaultUsers() throws IOException {
        users.clear();
        String envAdminPass = System.getenv("ADMIN_INIT_PASSWORD");
        String adminPass = (envAdminPass != null && envAdminPass.trim().length() >= 8)
                ? envAdminPass.trim()
                : generateInitialPassword(10);
        String custPass = generateInitialPassword(10);

        createUser("admin", "ADMIN", adminPass);
        createUser("C1001", "CUSTOMER", custPass);
        saveUsers();
        activityLog.log("SYSTEM", "Initialized default users (admin, C1001)");

        System.out.println("=== First-Run Initial Passwords (shown once) ===");
        if (envAdminPass == null || envAdminPass.trim().length() < 8) {
            System.out.println("Admin    -> ID: admin | Password: " + adminPass);
        } else {
            System.out.println("Admin    -> ID: admin | Password: (set via ADMIN_INIT_PASSWORD)");
        }
        System.out.println("Customer -> ID: C1001 | Password: " + custPass);
        System.out.println("================================================");
    }

    public synchronized void createUser(String id, String role, String rawPassword) throws IOException {
        createUser(id, role, rawPassword, "");
    }

    public synchronized void createUser(String id, String role, String rawPassword, String email) throws IOException {
        String salt = generateSalt();
        String hash = hashPassword(salt, rawPassword);
        String cleanEmail = email == null ? "" : email.trim().toLowerCase();
        User user = "ADMIN".equalsIgnoreCase(role)
                ? new Admin(id, salt, hash, 0, 0L, true, cleanEmail)
                : new Customer(id, salt, hash, 0, 0L, true, cleanEmail);
        users.put(id, user);
        saveUsers();
    }

    public synchronized User findByEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        String target = email.trim().toLowerCase();
        for (User u : users.values()) {
            if (target.equalsIgnoreCase(u.getEmail())) {
                return u;
            }
        }
        return null;
    }

    public synchronized boolean emailExists(String email) {
        return findByEmail(email) != null;
    }

    public synchronized String createSessionForUser(User user, String source) {
        String token = generateSessionToken();
        String csrf = generateSessionToken();
        sessions.put(token, new SessionData(user, System.currentTimeMillis() + SESSION_TTL_MILLIS, csrf));
        activityLog.log(user.getId(), source + " (" + user.getRole() + ")");
        return token;
    }

    public synchronized boolean userExists(String id) {
        return users.containsKey(id);
    }

    public synchronized CustomerService.ActionResult changePassword(String userId, String currentPassword, String newPassword) throws IOException {
        User user = users.get(userId);
        if (user == null || !user.isActive()) {
            return CustomerService.ActionResult.error("User account not found.");
        }
        if (currentPassword == null || newPassword == null || newPassword.trim().length() < 6) {
            return CustomerService.ActionResult.error("New password must be at least 6 characters.");
        }
        String candidateHash = hashPassword(user.getSalt(), currentPassword);
        boolean matches = MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                user.getPasswordHash().getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            return CustomerService.ActionResult.error("Current password is incorrect.");
        }
        String newSalt = generateSalt();
        String newHash = hashPassword(newSalt, newPassword.trim());
        User updated = "ADMIN".equals(user.getRole())
                ? new Admin(user.getId(), newSalt, newHash, 0, 0L, true, user.getEmail())
                : new Customer(user.getId(), newSalt, newHash, 0, 0L, true, user.getEmail());
        users.put(user.getId(), updated);
        saveUsers();
        refreshSessionUser(updated);
        activityLog.log(user.getId(), "PASSWORD_CHANGED");
        return CustomerService.ActionResult.ok("Password updated successfully.");
    }

    public synchronized CustomerService.ActionResult unlockUser(String adminId, String targetUserId) throws IOException {
        User user = users.get(targetUserId);
        if (user == null || !user.isActive()) {
            return CustomerService.ActionResult.error("Active user '" + targetUserId + "' not found.");
        }
        user.setFailedAttempts(0);
        user.setLockedUntilMillis(0L);
        saveUsers();
        activityLog.log(adminId, "ACCOUNT_UNLOCKED (" + targetUserId + ")");
        return CustomerService.ActionResult.ok("Account '" + targetUserId + "' unlocked.");
    }

    public synchronized CustomerService.ActionResult resetUserPassword(String adminId, String targetUserId) throws IOException {
        User user = users.get(targetUserId);
        if (user == null || !user.isActive()) {
            return CustomerService.ActionResult.error("Active user '" + targetUserId + "' not found.");
        }
        String oneTimePassword = generateInitialPassword(10);
        String newSalt = generateSalt();
        String newHash = hashPassword(newSalt, oneTimePassword);
        User updated = "ADMIN".equals(user.getRole())
                ? new Admin(user.getId(), newSalt, newHash, 0, 0L, true, user.getEmail())
                : new Customer(user.getId(), newSalt, newHash, 0, 0L, true, user.getEmail());
        users.put(user.getId(), updated);
        saveUsers();
        refreshSessionUser(updated);
        activityLog.log(adminId, "PASSWORD_RESET (" + targetUserId + ")");
        return CustomerService.ActionResult.ok("Password reset for '" + targetUserId + "'. New one-time password: " + oneTimePassword);
    }

    private void refreshSessionUser(User updated) {
        for (SessionData session : sessions.values()) {
            if (updated.getId().equals(session.user.getId())) {
                session.user = updated;
            }
        }
    }

    public synchronized void disableUser(String id) throws IOException {
        User user = users.get(id);
        if (user != null) {
            user.setActive(false);
            saveUsers();
            Iterator<Map.Entry<String, SessionData>> it = sessions.entrySet().iterator();
            while (it.hasNext()) {
                if (id.equals(it.next().getValue().user.getId())) {
                    it.remove();
                }
            }
        }
    }

    public synchronized LoginResult authenticate(String id, String password) throws IOException {
        return authenticate(id, password, "local");
    }

    public synchronized LoginResult authenticate(String id, String password, String clientIp) throws IOException {
        long now = System.currentTimeMillis();
        String ipKey = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp;
        if (isIpThrottled(ipKey, now)) {
            activityLog.log("SYSTEM", "LOGIN_THROTTLED (ip=" + ipKey + ")");
            return LoginResult.failure("Too many failed login attempts from this IP. Please wait a few minutes.");
        }

        if (id == null || id.isBlank() || password == null) {
            return LoginResult.failure("Please enter both User ID and Password.");
        }
        User user = users.get(id.trim());
        if (user == null) {
            user = findByEmail(id.trim());
        }
        if (user == null) {
            recordIpFailure(ipKey, now);
            activityLog.log(id.trim(), "LOGIN_FAILED (unknown user)");
            return LoginResult.failure("Invalid User ID or Password.");
        }

        if (!user.isActive()) {
            activityLog.log(user.getId(), "LOGIN_BLOCKED (account disabled)");
            return LoginResult.failure("Account has been disabled.");
        }

        if (user.isLocked(now)) {
            long remainingSeconds = Math.max(1, (user.getLockedUntilMillis() - now + 999) / 1000);
            long mins = (remainingSeconds + 59) / 60;
            activityLog.log(user.getId(), "LOGIN_BLOCKED (locked)");
            return LoginResult.failure("Account is locked. Try again in about " + mins + " minute(s).");
        }

        if (user.getLockedUntilMillis() > 0 && now >= user.getLockedUntilMillis()) {
            user.setLockedUntilMillis(0L);
            user.setFailedAttempts(0);
            saveUsers();
        }

        String candidateHash = hashPassword(user.getSalt(), password);
        boolean matches = MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                user.getPasswordHash().getBytes(StandardCharsets.UTF_8)
        );

        if (!matches) {
            recordIpFailure(ipKey, now);
            int attempts = user.getFailedAttempts() + 1;
            user.setFailedAttempts(attempts);
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                user.setLockedUntilMillis(now + LOCKOUT_DURATION_MILLIS);
                saveUsers();
                activityLog.log(user.getId(), "ACCOUNT_LOCKED (15 minutes after 5 failed attempts)");
                return LoginResult.failure("Account locked for 15 minutes after " + MAX_FAILED_ATTEMPTS + " failed attempts.");
            }
            saveUsers();
            int remaining = MAX_FAILED_ATTEMPTS - attempts;
            activityLog.log(user.getId(), "LOGIN_FAILED (attempt " + attempts + "/" + MAX_FAILED_ATTEMPTS + ")");
            return LoginResult.failure("Invalid password. " + remaining + " attempt(s) remaining before 15-minute lockout.");
        }

        ipThrottles.remove(ipKey);
        if (user.getFailedAttempts() > 0 || user.getLockedUntilMillis() > 0) {
            user.setFailedAttempts(0);
            user.setLockedUntilMillis(0L);
            saveUsers();
        }

        String token = createSessionForUser(user, "LOGIN_SUCCESS");
        return LoginResult.success(user, token);
    }

    private boolean isIpThrottled(String ipKey, long now) {
        IpThrottle t = ipThrottles.get(ipKey);
        if (t == null) {
            return false;
        }
        if (now - t.windowStartMillis > IP_WINDOW_MILLIS) {
            ipThrottles.remove(ipKey);
            return false;
        }
        return t.failures >= MAX_IP_FAILED_ATTEMPTS;
    }

    private void recordIpFailure(String ipKey, long now) {
        IpThrottle t = ipThrottles.get(ipKey);
        if (t == null || now - t.windowStartMillis > IP_WINDOW_MILLIS) {
            ipThrottles.put(ipKey, new IpThrottle(now, 1));
        } else {
            t.failures++;
        }
    }

    public User getUserBySession(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        SessionData session = sessions.get(token);
        if (session == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (now > session.expiresAtMillis || !session.user.isActive()) {
            sessions.remove(token);
            return null;
        }
        session.expiresAtMillis = now + SESSION_TTL_MILLIS;
        return session.user;
    }

    public String getCsrfToken(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            return null;
        }
        SessionData session = sessions.get(sessionToken);
        return session == null ? null : session.csrfToken;
    }

    public boolean isValidCsrf(String sessionToken, String submittedCsrf) {
        String expected = getCsrfToken(sessionToken);
        if (expected == null || submittedCsrf == null || submittedCsrf.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                submittedCsrf.getBytes(StandardCharsets.UTF_8));
    }

    public synchronized void expireSessionForTest(String token) {
        SessionData session = sessions.get(token);
        if (session != null) {
            session.expiresAtMillis = System.currentTimeMillis() - 1000L;
        }
    }

    public void logout(String token) {
        if (token != null) {
            SessionData removed = sessions.remove(token);
            if (removed != null) {
                activityLog.log(removed.user.getId(), "LOGOUT");
            }
        }
    }

    private static class SessionData {
        User user;
        long expiresAtMillis;
        final String csrfToken;

        SessionData(User user, long expiresAtMillis, String csrfToken) {
            this.user = user;
            this.expiresAtMillis = expiresAtMillis;
            this.csrfToken = csrfToken;
        }
    }

    private static class IpThrottle {
        final long windowStartMillis;
        int failures;

        IpThrottle(long windowStartMillis, int failures) {
            this.windowStartMillis = windowStartMillis;
            this.failures = failures;
        }
    }

    public String generateInitialPassword(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(PASSWORD_CHARS.charAt(random.nextInt(PASSWORD_CHARS.length())));
        }
        return sb.toString();
    }

    private synchronized void saveUsers() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("ID,role,salt,password_hash,failed_attempts,locked_until,active,email");
        for (User u : users.values()) {
            lines.add(String.join(",",
                    u.getId(),
                    u.getRole(),
                    u.getSalt(),
                    u.getPasswordHash(),
                    String.valueOf(u.getFailedAttempts()),
                    String.valueOf(u.getLockedUntilMillis()),
                    String.valueOf(u.isActive()),
                    u.getEmail()));
        }
        fileStore.writeLines(USERS_FILE, lines);
    }

    private String generateSalt() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private String generateSessionToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashPassword(String saltBase64, String password) {
        try {
            byte[] saltBytes = Base64.getDecoder().decode(saltBase64);
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), saltBytes, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] hash = factory.generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(hash);
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 not available", e);
        }
    }

    private int parseIntSafe(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private long parseLongSafe(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    public static class LoginResult {
        private final boolean success;
        private final String message;
        private final User user;
        private final String sessionToken;

        private LoginResult(boolean success, String message, User user, String sessionToken) {
            this.success = success;
            this.message = message;
            this.user = user;
            this.sessionToken = sessionToken;
        }

        public static LoginResult success(User user, String token) {
            return new LoginResult(true, "Login successful", user, token);
        }

        public static LoginResult failure(String message) {
            return new LoginResult(false, message, null, null);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }

        public User getUser() {
            return user;
        }

        public String getSessionToken() {
            return sessionToken;
        }
    }
}
