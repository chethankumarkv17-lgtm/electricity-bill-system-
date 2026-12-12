# Electricity Bill Management System — Phase 1: Requirements

## 1. Introduction: Problems with Manual Electricity Billing
Manual electricity billing relies on paper registers, hand-written meter logs, and manual slab calculations. This leads to:
- **Calculation errors** when applying multi-slab tariff rates by hand.
- **Duplicate or missing bills** when tracking monthly records across paper files.
- **No automatic anomaly checks** to spot sudden spikes in customer electricity usage.
- **Poor security and auditability**, since paper records can be altered or lost without any trace.
- **Slow complaint handling**, with no clear link between a complaint, its bill, and its resolution.

---

## 2. Objectives and Scope
- **Scope:** Designed for **one electricity office** running on **one computer**, using **demo payment only** (no real payment gateway or external database).
- **Objectives:**
  1. Automate slab-based electricity bill calculation in pure Java (JDK 21).
  2. Provide separate, password-protected web portals for **Admin** and **Customer** roles.
  3. Persist all records reliably in plain-text/CSV files on local disk.
  4. Enforce strict billing rules and log all important actions for auditing.

---

## 3. Admin Features
- **Manage Customers:** Add new customers (automatically assigning the next consumer number and a one-time password), search, edit, and delete customers (which disables their login).
- **Manage Tariff:** View and update the three-slab unit rates (`4`, `6`, `8` by default) while keeping old bills at their original rates.
- **Generate & Cancel Bills:** Enter previous and current meter readings for a month, detect unusual usage (`>50%` above average), and cancel the latest unpaid bill if needed.
- **Resolve Complaints:** View customer complaints and reply/resolve them.
- **View Activity Log:** Inspect timestamped system events (without storing or logging passwords).

---

## 4. Customer Features
- **View Details & Bills:** Log in to see personal bills and open detailed bill pages.
- **See Bill Calculation:** View the exact unit breakdown across slabs (`Bill Explanation`) and any high-usage alert.
- **Pay Bill (Demo):** Pay an unpaid bill once; paid bills cannot be paid again.
- **Raise Complaints:** Submit a complaint on a bill and read the Admin's reply.

---

## 5. Non-Functional Requirements
- **Security:** Salted PBKDF2 password hashes, `HttpOnly; SameSite=Strict` session cookies, 15-minute lockout after 5 wrong login attempts, role-based access control, and HTML escaping for all user-typed text.
- **Reliable Saving:** Thread-safe (`synchronized`) file reads and writes to `data/` so records survive server restarts.
- **Ease of Use:** Clean, browser-based HTML forms generated directly by Java with clear validation messages.

---

## 6. Software Needed
- **Java Development Kit (JDK) 21** (uses `com.sun.net.httpserver.HttpServer` and standard JDK libraries only).
- **Web Browser** (Chrome, Edge, or Firefox) to access `http://127.0.0.1:8080`.
- **No external frameworks, libraries, or databases** are required.
