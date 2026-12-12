package web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import model.User;
import service.AuthService;
import service.CustomerService;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles /, /login, /logout, /signup, /verify-email, /auth/google, and /change-password.
 */
public class LoginHandler implements HttpHandler {
    private static final long OTP_TTL_MILLIS = 10L * 60L * 1000L;

    private final AuthService authService;
    private final CustomerService customerService;
    private final boolean cookieSecure;
    private final boolean enableDemoGoogle;
    private final boolean enableDemoEmail;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, PendingSignup> pendingSignups = new ConcurrentHashMap<>();

    public LoginHandler(AuthService authService, CustomerService customerService) {
        this(authService, customerService, false, true, true);
    }

    public LoginHandler(AuthService authService, CustomerService customerService,
                        boolean cookieSecure, boolean enableDemoGoogle, boolean enableDemoEmail) {
        this.authService = authService;
        this.customerService = customerService;
        this.cookieSecure = cookieSecure;
        this.enableDemoGoogle = enableDemoGoogle;
        this.enableDemoEmail = enableDemoEmail;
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
                System.err.println("LoginHandler I/O error: " + e.getMessage());
                WebHelper.sendErrorPage(exchange, 500, "500 - Server Error", "An unexpected error occurred.");
            }
        } catch (Exception e) {
            System.err.println("LoginHandler error: " + e.getMessage());
            WebHelper.sendErrorPage(exchange, 500, "500 - Server Error", "An unexpected error occurred.");
        }
    }

    private void handleInternal(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        if ("/logout".equals(path)) {
            String token = WebHelper.getSessionToken(exchange);
            authService.logout(token);
            clearSessionCookie(exchange);
            WebHelper.redirect(exchange, "/login");
            return;
        }

        if ("/".equals(path)) {
            User current = WebHelper.getAuthenticatedUser(exchange, authService);
            if (current != null) {
                WebHelper.redirect(exchange, current.getHomePath());
            } else {
                WebHelper.redirect(exchange, "/login");
            }
            return;
        }

        if ("/login".equals(path)) {
            if ("GET".equalsIgnoreCase(method)) {
                User current = WebHelper.getAuthenticatedUser(exchange, authService);
                if (current != null) {
                    WebHelper.redirect(exchange, current.getHomePath());
                    return;
                }
                showLoginPage(exchange, null);
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                Map<String, String> form = WebHelper.parseFormBody(exchange);
                String id = form.getOrDefault("id", "");
                String password = form.getOrDefault("password", "");
                AuthService.LoginResult result = authService.authenticate(id, password, WebHelper.getClientIp(exchange));

                if (result.isSuccess()) {
                    setSessionCookie(exchange, result.getSessionToken());
                    WebHelper.redirect(exchange, result.getUser().getHomePath());
                } else {
                    showLoginPage(exchange, result.getMessage());
                }
                return;
            }
        }

        if ("/signup".equals(path)) {
            if (!enableDemoEmail) {
                WebHelper.sendErrorPage(exchange, 403, "403 - Disabled", "Email demo sign-up is disabled in this environment.");
                return;
            }
            if ("GET".equalsIgnoreCase(method)) {
                showSignupPage(exchange, null);
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                handleSignupPost(exchange);
                return;
            }
        }

        if ("/verify-email".equals(path) && "POST".equalsIgnoreCase(method)) {
            if (!enableDemoEmail) {
                WebHelper.sendErrorPage(exchange, 403, "403 - Disabled", "Email demo verification is disabled in this environment.");
                return;
            }
            handleVerifyEmailPost(exchange);
            return;
        }

        if ("/auth/google".equals(path)) {
            if (!enableDemoGoogle) {
                WebHelper.sendErrorPage(exchange, 403, "403 - Disabled", "Demo Google Sign-In is disabled in this environment.");
                return;
            }
            if ("GET".equalsIgnoreCase(method)) {
                showGoogleDemoPage(exchange, null);
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                handleGoogleDemoPost(exchange);
                return;
            }
        }

        if ("/change-password".equals(path)) {
            User current = WebHelper.getAuthenticatedUser(exchange, authService);
            if (current == null) {
                WebHelper.redirect(exchange, "/login");
                return;
            }
            if ("GET".equalsIgnoreCase(method)) {
                showChangePasswordPage(exchange, current, null, true);
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                Map<String, String> form = WebHelper.parseFormBody(exchange);
                if (!WebHelper.isValidCsrf(exchange, authService, form)) {
                    WebHelper.sendErrorPage(exchange, 403, "403 - Invalid CSRF Token", "Please reload the page and try again.");
                    return;
                }
                CustomerService.ActionResult res = authService.changePassword(
                        current.getId(),
                        form.get("currentPassword"),
                        form.get("newPassword"));
                showChangePasswordPage(exchange, current, res.getMessage(), res.isSuccess());
                return;
            }
        }

        WebHelper.sendErrorPage(exchange, 404, "404 - Page Not Found", "The requested page does not exist.");
    }

    private void handleSignupPost(HttpExchange exchange) throws IOException {
        Map<String, String> form = WebHelper.parseFormBody(exchange);
        String name = form.getOrDefault("name", "").trim();
        String email = form.getOrDefault("email", "").trim().toLowerCase(Locale.ROOT);
        String address = form.getOrDefault("address", "").trim();
        String phone = form.getOrDefault("phone", "").trim();
        String password = form.getOrDefault("password", "").trim();

        if (name.isEmpty() || name.contains(",") || name.contains("\n") || name.contains("\r")
                || address.isEmpty() || address.contains(",") || address.contains("\n") || address.contains("\r")) {
            showSignupPage(exchange, "Name and address are required and cannot contain commas or line breaks.");
            return;
        }
        if (!email.matches("[^@\\s,]+@[^@\\s,]+\\.[^@\\s,]+")) {
            showSignupPage(exchange, "Please enter a valid email address.");
            return;
        }
        if (authService.emailExists(email)) {
            showSignupPage(exchange, "An account with this email already exists.");
            return;
        }
        if (!phone.matches("\\d{10}")) {
            showSignupPage(exchange, "Phone number must be exactly 10 digits.");
            return;
        }
        if (password.length() < 6) {
            showSignupPage(exchange, "Password must be at least 6 characters.");
            return;
        }

        String otp = String.format("%06d", random.nextInt(1_000_000));
        pendingSignups.put(email, new PendingSignup(name, email, address, phone, password, otp,
                System.currentTimeMillis() + OTP_TTL_MILLIS));

        System.out.println("[DEMO EMAIL] To: " + email + " | Verification OTP: " + otp);
        showVerifyEmailPage(exchange, email, null);
    }

    private void handleVerifyEmailPost(HttpExchange exchange) throws IOException {
        Map<String, String> form = WebHelper.parseFormBody(exchange);
        String email = form.getOrDefault("email", "").trim().toLowerCase(Locale.ROOT);
        String otp = form.getOrDefault("otp", "").trim();

        PendingSignup pending = pendingSignups.get(email);
        if (pending == null || System.currentTimeMillis() > pending.expiresAtMillis) {
            pendingSignups.remove(email);
            showSignupPage(exchange, "Verification session expired or not found. Please sign up again.");
            return;
        }
        if (!pending.otp.equals(otp)) {
            pending.attempts++;
            if (pending.attempts >= 5) {
                pendingSignups.remove(email);
                showSignupPage(exchange, "Too many invalid OTP attempts. Please sign up again.");
            } else {
                int left = 5 - pending.attempts;
                showVerifyEmailPage(exchange, email, "Invalid OTP code. " + left + " attempt(s) remaining.");
            }
            return;
        }

        pendingSignups.remove(email);
        AuthService.LoginResult result = customerService.registerCustomerWithEmail(
                pending.name, pending.email, pending.address, pending.phone, pending.password);
        if (!result.isSuccess()) {
            showSignupPage(exchange, result.getMessage());
            return;
        }
        setSessionCookie(exchange, result.getSessionToken());
        WebHelper.redirect(exchange, result.getUser().getHomePath());
    }

    private void handleGoogleDemoPost(HttpExchange exchange) throws IOException {
        Map<String, String> form = WebHelper.parseFormBody(exchange);
        AuthService.LoginResult result = customerService.loginOrRegisterGoogleDemo(
                form.get("name"),
                form.get("email"),
                form.get("address"),
                form.get("phone"));
        if (!result.isSuccess()) {
            showGoogleDemoPage(exchange, result.getMessage());
            return;
        }
        setSessionCookie(exchange, result.getSessionToken());
        WebHelper.redirect(exchange, result.getUser().getHomePath());
    }

    private void setSessionCookie(HttpExchange exchange, String token) {
        String secureAttr = cookieSecure ? "; Secure" : "";
        exchange.getResponseHeaders().add("Set-Cookie",
                WebHelper.SESSION_COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict" + secureAttr);
    }

    private void clearSessionCookie(HttpExchange exchange) {
        String secureAttr = cookieSecure ? "; Secure" : "";
        exchange.getResponseHeaders().add("Set-Cookie",
                WebHelper.SESSION_COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict" + secureAttr);
    }

    private void showLoginPage(HttpExchange exchange, String errorMessage) throws IOException {
        String errorHtml = (errorMessage == null || errorMessage.isBlank())
                ? ""
                : "<div class='alert alert-error'>" + WebHelper.escapeHtml(errorMessage) + "</div>";

        String googleSection = enableDemoGoogle
                ? """
                  <div class="divider">or</div>
                  <a href="/auth/google" class="google-btn">
                      <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true">
                          <path fill="#EA4335" d="M12 10.2v3.9h5.4c-.2 1.3-1.5 3.8-5.4 3.8-3.3 0-6-2.7-6-6s2.7-6 6-6c1.9 0 3.1.8 3.8 1.5l2.6-2.5C16.7 3.3 14.6 2.4 12 2.4 6.7 2.4 2.4 6.7 2.4 12s4.3 9.6 9.6 9.6c5.5 0 9.2-3.9 9.2-9.4 0-.6-.1-1.1-.2-1.6H12z"/>
                      </svg>
                      Continue with Google (Demo)
                  </a>
                  """
                : "";

        String signupSection = enableDemoEmail
                ? """
                  <p style="margin-top: 18px; text-align: center; font-size: 14px; color: #475569;">
                      New customer? <a href="/signup"><strong>Sign up with Email</strong></a>
                  </p>
                  """
                : "";

        String body = """
                <div class="topbar">
                    <h1>&#9889; Electricity Bill Management System</h1>
                </div>
                <div class="container" style="max-width: 430px;">
                    <h2>Sign In</h2>
                    <p style="color: #475569; font-size: 14px; margin-top: -6px; margin-bottom: 18px;">
                        Access your Admin or Customer billing portal
                    </p>
                    %s
                    <form method="POST" action="/login">
                        <label for="id">User ID / Consumer Number or Email</label>
                        <input type="text" id="id" name="id" required placeholder="e.g. admin, C1001, or email">
                        <label for="password">Password</label>
                        <input type="password" id="password" name="password" required placeholder="Enter password">
                        <button type="submit" style="width:100%%;">Login</button>
                    </form>
                    %s
                    %s
                    <p style="margin-top: 8px; text-align: center; font-size: 12px; color: #64748b;">
                        First-run passwords are printed once in the server terminal.
                    </p>
                </div>
                """.formatted(errorHtml, googleSection, signupSection);

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Login - Electricity Bill System", body));
    }

    private void showSignupPage(HttpExchange exchange, String errorMessage) throws IOException {
        String errorHtml = (errorMessage == null || errorMessage.isBlank())
                ? ""
                : "<div class='alert alert-error'>" + WebHelper.escapeHtml(errorMessage) + "</div>";

        String body = """
                <div class="topbar">
                    <h1>&#9889; Electricity Bill Management System</h1>
                    <div class="topbar-actions"><a href="/login">Back to Login</a></div>
                </div>
                <div class="container" style="max-width: 480px;">
                    <h2>Sign Up with Email</h2>
                    %s
                    <form method="POST" action="/signup">
                        <label>Full Name</label>
                        <input type="text" name="name" required placeholder="Your full name">
                        <label>Email Address</label>
                        <input type="text" name="email" required placeholder="you@example.com">
                        <label>Address</label>
                        <input type="text" name="address" required placeholder="Street address">
                        <label>10-Digit Phone</label>
                        <input type="text" name="phone" required pattern="\\d{10}" placeholder="10 digits e.g. 9876543210">
                        <label>Password (min 6 characters)</label>
                        <input type="password" name="password" required minlength="6" placeholder="Choose a password">
                        <button type="submit" style="width:100%%;">Send Verification OTP</button>
                    </form>
                </div>
                """.formatted(errorHtml);

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Sign Up - Electricity Bill System", body));
    }

    private void showVerifyEmailPage(HttpExchange exchange, String email, String errorMessage) throws IOException {
        String errorHtml = (errorMessage == null || errorMessage.isBlank())
                ? ""
                : "<div class='alert alert-error'>" + WebHelper.escapeHtml(errorMessage) + "</div>";

        String body = """
                <div class="topbar">
                    <h1>&#9889; Verify Email (Demo)</h1>
                    <div class="topbar-actions"><a href="/signup">Start Over</a></div>
                </div>
                <div class="container" style="max-width: 460px;">
                    <h2>Enter Verification Code</h2>
                    <div class="alert alert-info">
                        A 6-digit demo verification OTP for <strong>%s</strong> was printed in the server terminal.
                    </div>
                    %s
                    <form method="POST" action="/verify-email">
                        <input type="hidden" name="email" value="%s">
                        <label>6-Digit OTP</label>
                        <input type="text" name="otp" required pattern="\\d{6}" placeholder="e.g. 123456">
                        <button type="submit" style="width:100%%;">Verify &amp; Create Account</button>
                    </form>
                </div>
                """.formatted(WebHelper.escapeHtml(email), errorHtml, WebHelper.escapeHtml(email));

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Verify Email", body));
    }

    private void showGoogleDemoPage(HttpExchange exchange, String errorMessage) throws IOException {
        String errorHtml = (errorMessage == null || errorMessage.isBlank())
                ? ""
                : "<div class='alert alert-error'>" + WebHelper.escapeHtml(errorMessage) + "</div>";

        String body = """
                <div class="topbar">
                    <h1>&#9889; Google Sign-In (Demo)</h1>
                    <div class="topbar-actions"><a href="/login">Back to Login</a></div>
                </div>
                <div class="container" style="max-width: 460px;">
                    <h2>Continue with Google (Local Demo)</h2>
                    <div class="alert alert-info">
                        Offline demo mode: enter a Google email to sign in or automatically create a Customer account.
                    </div>
                    %s
                    <form method="POST" action="/auth/google">
                        <label>Google Email</label>
                        <input type="text" name="email" required placeholder="user@gmail.com">
                        <label>Full Name (for new account)</label>
                        <input type="text" name="name" placeholder="Your name">
                        <label>Address (optional, for new account)</label>
                        <input type="text" name="address" placeholder="Street address">
                        <label>10-Digit Phone (optional, for new account)</label>
                        <input type="text" name="phone" pattern="\\d{10}" placeholder="9876543210">
                        <button type="submit" style="width:100%%;">Sign in with Google</button>
                    </form>
                </div>
                """.formatted(errorHtml);

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Google Sign-In (Demo)", body));
    }

    private void showChangePasswordPage(HttpExchange exchange, User user, String message, boolean isSuccess) throws IOException {
        String alertHtml = (message == null || message.isBlank())
                ? ""
                : "<div class='alert " + (isSuccess ? "alert-info" : "alert-error") + "'>" + WebHelper.escapeHtml(message) + "</div>";

        String body = """
                <div class="topbar">
                    <h1>&#9889; Change Password (%s)</h1>
                    <div class="topbar-actions">
                        <a href="%s">Home</a>
                        <a href="/logout" class="btn-logout">Logout</a>
                    </div>
                </div>
                <div class="container" style="max-width: 460px;">
                    <h2>Update Your Password</h2>
                    %s
                    <form method="POST" action="/change-password">
                        %s
                        <label>Current Password</label>
                        <input type="password" name="currentPassword" required>
                        <label>New Password (min 6 characters)</label>
                        <input type="password" name="newPassword" required minlength="6">
                        <button type="submit">Change Password</button>
                    </form>
                </div>
                """.formatted(
                WebHelper.escapeHtml(user.getId()),
                WebHelper.escapeHtml(user.getHomePath()),
                alertHtml,
                WebHelper.csrfInput(exchange, authService)
        );

        WebHelper.sendHtml(exchange, 200, WebHelper.pageLayout("Change Password", body));
    }

    private static class PendingSignup {
        final String name;
        final String email;
        final String address;
        final String phone;
        final String password;
        final String otp;
        final long expiresAtMillis;
        int attempts = 0;

        PendingSignup(String name, String email, String address, String phone,
                      String password, String otp, long expiresAtMillis) {
            this.name = name;
            this.email = email;
            this.address = address;
            this.phone = phone;
            this.password = password;
            this.otp = otp;
            this.expiresAtMillis = expiresAtMillis;
        }
    }
}
