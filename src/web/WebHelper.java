package web;

import com.sun.net.httpserver.HttpExchange;
import model.User;
import service.AuthService;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared HTTP, cookie, form parsing, and modern HTML/CSS rendering helpers.
 */
public final class WebHelper {
    public static final String SESSION_COOKIE = "SESSION_ID";

    private WebHelper() {
    }

    public static void sendHtml(HttpExchange exchange, int statusCode, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Content-Security-Policy",
                "default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors 'none'");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    public static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    public static void sendErrorPage(HttpExchange exchange, int status, String title, String message) throws IOException {
        String body = "<div class='container'><h2>" + escapeHtml(title) + "</h2><p>"
                + escapeHtml(message) + "</p><a href='/'>Go Home</a></div>";
        sendHtml(exchange, status, pageLayout(title, body));
    }

    public static String urlEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    public static String getClientIp(HttpExchange exchange) {
        String forwarded = exchange.getRequestHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        InetSocketAddress remote = exchange.getRemoteAddress();
        return (remote != null && remote.getAddress() != null)
                ? remote.getAddress().getHostAddress()
                : "unknown";
    }

    public static String csrfInput(HttpExchange exchange, AuthService authService) {
        String csrf = authService.getCsrfToken(getSessionToken(exchange));
        return "<input type='hidden' name='csrf' value='" + escapeHtml(csrf == null ? "" : csrf) + "'>";
    }

    public static boolean isValidCsrf(HttpExchange exchange, AuthService authService, Map<String, String> form) {
        return authService.isValidCsrf(getSessionToken(exchange), form.get("csrf"));
    }

    public static Map<String, String> parseFormBody(HttpExchange exchange) throws IOException {
        final int maxBytes = 65536;
        try (InputStream is = exchange.getRequestBody()) {
            byte[] data = is.readNBytes(maxBytes + 1);
            if (data.length > maxBytes) {
                throw new IOException("Request body too large");
            }
            String body = new String(data, StandardCharsets.UTF_8);
            return parseUrlEncoded(body);
        }
    }

    public static Map<String, String> parseQueryParams(HttpExchange exchange) {
        String query = exchange.getRequestURI().getRawQuery();
        return parseUrlEncoded(query == null ? "" : query);
    }

    private static Map<String, String> parseUrlEncoded(String raw) {
        Map<String, String> params = new HashMap<>();
        if (raw == null || raw.isBlank()) {
            return params;
        }
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                params.put(key, val);
            }
        }
        return params;
    }

    public static String getSessionToken(HttpExchange exchange) {
        List<String> cookies = exchange.getRequestHeaders().get("Cookie");
        if (cookies == null) {
            return null;
        }
        for (String header : cookies) {
            for (String part : header.split(";")) {
                String trimmed = part.trim();
                if (trimmed.startsWith(SESSION_COOKIE + "=")) {
                    return trimmed.substring(SESSION_COOKIE.length() + 1);
                }
            }
        }
        return null;
    }

    public static User getAuthenticatedUser(HttpExchange exchange, AuthService authService) {
        String token = getSessionToken(exchange);
        return authService.getUserBySession(token);
    }

    public static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    public static String statusBadge(String status) {
        String s = status == null ? "" : status.trim().toUpperCase();
        String cls = switch (s) {
            case "PAID", "RESOLVED" -> "badge badge-success";
            case "UNPAID", "OPEN" -> "badge badge-warn";
            case "CANCELLED" -> "badge badge-muted";
            default -> "badge";
        };
        return "<span class='" + cls + "'>" + escapeHtml(s) + "</span>";
    }

    public static String pageLayout(String title, String bodyContent) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <title>%s</title>
                    <style>
                        :root {
                            --bg: #f1f5f9;
                            --surface: #ffffff;
                            --text: #0f172a;
                            --muted: #475569;
                            --border: #e2e8f0;
                            --primary: #1d4ed8;
                            --primary-hover: #1e40af;
                            --navy: #0f172a;
                            --danger: #dc2626;
                            --danger-hover: #b91c1c;
                            --success: #16a34a;
                        }
                        * { box-sizing: border-box; }
                        body {
                            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, Arial, sans-serif;
                            background: var(--bg);
                            color: var(--text);
                            margin: 0;
                            padding: 0;
                            line-height: 1.5;
                        }
                        a { color: var(--primary); text-decoration: none; }
                        a:hover { text-decoration: underline; }
                        .topbar {
                            background: linear-gradient(135deg, #0f172a 0%%, #1e3a8a 100%%);
                            color: #fff;
                            padding: 14px 28px;
                            display: flex;
                            justify-content: space-between;
                            align-items: center;
                            flex-wrap: wrap;
                            gap: 12px;
                            box-shadow: 0 2px 10px rgba(15, 23, 42, 0.15);
                            position: sticky;
                            top: 0;
                            z-index: 10;
                        }
                        .topbar h1 { margin: 0; font-size: 18px; font-weight: 600; letter-spacing: -0.01em; }
                        .topbar-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
                        .topbar a {
                            color: #fff;
                            text-decoration: none;
                            background: rgba(255, 255, 255, 0.14);
                            padding: 7px 13px;
                            border-radius: 7px;
                            font-size: 13px;
                            font-weight: 500;
                            transition: background 0.15s ease;
                        }
                        .topbar a:hover { background: rgba(255, 255, 255, 0.24); text-decoration: none; }
                        .topbar a.btn-logout { background: #dc2626; }
                        .topbar a.btn-logout:hover { background: #b91c1c; }
                        .subnav {
                            background: #fff;
                            border-bottom: 1px solid var(--border);
                            padding: 10px 28px;
                            display: flex;
                            gap: 18px;
                            flex-wrap: wrap;
                            font-size: 14px;
                            font-weight: 500;
                        }
                        .subnav a { color: var(--muted); padding: 4px 2px; }
                        .subnav a:hover { color: var(--primary); text-decoration: none; }
                        .container {
                            max-width: 960px;
                            margin: 30px auto;
                            background: var(--surface);
                            padding: 28px 32px;
                            border-radius: 12px;
                            border: 1px solid var(--border);
                            box-shadow: 0 4px 20px rgba(15, 23, 42, 0.06);
                        }
                        h2 { margin-top: 0; color: var(--navy); font-size: 22px; font-weight: 700; letter-spacing: -0.02em; }
                        h3 { color: var(--navy); font-size: 17px; margin-top: 22px; margin-bottom: 10px; }
                        label { display: block; margin-top: 14px; font-weight: 600; font-size: 13px; color: #334155; }
                        input[type=text], input[type=password], input[type=number], select, textarea {
                            width: 100%%;
                            padding: 10px 12px;
                            margin-top: 6px;
                            border: 1px solid #cbd5e1;
                            border-radius: 8px;
                            font-family: inherit;
                            font-size: 14px;
                            background: #fff;
                            transition: border-color 0.15s, box-shadow 0.15s;
                        }
                        input:focus, select:focus, textarea:focus {
                            outline: none;
                            border-color: var(--primary);
                            box-shadow: 0 0 0 3px rgba(29, 78, 216, 0.15);
                        }
                        button, .btn {
                            margin-top: 18px;
                            background: var(--primary);
                            color: #fff;
                            border: none;
                            padding: 10px 18px;
                            border-radius: 8px;
                            cursor: pointer;
                            font-size: 14px;
                            font-weight: 600;
                            display: inline-block;
                            transition: background 0.15s ease, transform 0.05s ease;
                        }
                        button:hover, .btn:hover { background: var(--primary-hover); text-decoration: none; }
                        button:active { transform: translateY(1px); }
                        .alert {
                            padding: 12px 14px;
                            border-radius: 8px;
                            margin-bottom: 16px;
                            font-size: 14px;
                        }
                        .alert-error { background: #fef2f2; color: #991b1b; border: 1px solid #fecaca; }
                        .alert-info { background: #eff6ff; color: #1e40af; border: 1px solid #bfdbfe; }
                        .cards {
                            display: grid;
                            grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
                            gap: 16px;
                            margin-top: 18px;
                        }
                        .card {
                            border: 1px solid var(--border);
                            border-top: 3px solid var(--primary);
                            border-radius: 10px;
                            padding: 18px;
                            background: #f8fafc;
                            transition: box-shadow 0.15s ease, transform 0.15s ease;
                        }
                        .card:hover { box-shadow: 0 6px 16px rgba(15, 23, 42, 0.07); transform: translateY(-1px); }
                        .card h3 { margin: 0 0 6px 0; color: var(--navy); font-size: 15px; }
                        .card p { margin: 0; font-size: 13px; color: var(--muted); }
                        .stat-val { font-size: 26px !important; font-weight: 700; color: var(--primary) !important; margin-top: 4px !important; }
                        .table-wrap { overflow-x: auto; margin-top: 14px; border: 1px solid var(--border); border-radius: 10px; }
                        table { width: 100%%; border-collapse: collapse; font-size: 14px; background: #fff; }
                        th, td { padding: 11px 12px; text-align: left; border-bottom: 1px solid var(--border); }
                        th { background: #f8fafc; color: #334155; font-weight: 600; font-size: 13px; }
                        tbody tr:hover { background: #f8fafc; }
                        tbody tr:last-child td { border-bottom: none; }
                        .badge {
                            display: inline-block;
                            padding: 3px 9px;
                            border-radius: 999px;
                            font-size: 12px;
                            font-weight: 600;
                            background: #e2e8f0;
                            color: #334155;
                        }
                        .badge-success { background: #dcfce7; color: #166534; }
                        .badge-warn { background: #fef3c7; color: #92400e; }
                        .badge-muted { background: #f1f5f9; color: #64748b; }
                        .badge-danger { background: #fee2e2; color: #991b1b; }
                        .divider {
                            display: flex;
                            align-items: center;
                            text-align: center;
                            margin: 18px 0;
                            color: #94a3b8;
                            font-size: 12px;
                        }
                        .divider::before, .divider::after {
                            content: "";
                            flex: 1;
                            border-bottom: 1px solid var(--border);
                        }
                        .divider:not(:empty)::before { margin-right: 10px; }
                        .divider:not(:empty)::after { margin-left: 10px; }
                        .google-btn {
                            display: flex;
                            align-items: center;
                            justify-content: center;
                            gap: 10px;
                            width: 100%%;
                            padding: 10px 14px;
                            border: 1px solid #cbd5e1;
                            border-radius: 8px;
                            background: #fff;
                            color: #1e293b;
                            font-weight: 600;
                            font-size: 14px;
                            text-decoration: none;
                            transition: background 0.15s ease;
                        }
                        .google-btn:hover { background: #f8fafc; text-decoration: none; }
                        @media (max-width: 640px) {
                            .container { margin: 16px 12px; padding: 20px; }
                            .topbar, .subnav { padding: 12px 16px; }
                        }
                        @media print {
                            .topbar, .subnav, .no-print { display: none !important; }
                            .container { box-shadow: none; border: none; margin: 0; }
                            body { background: #fff; }
                        }
                    </style>
                </head>
                <body>
                %s
                </body>
                </html>
                """.formatted(escapeHtml(title), bodyContent);
    }
}
