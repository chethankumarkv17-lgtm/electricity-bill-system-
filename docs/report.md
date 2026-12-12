# ELECTRICITY BILL MANAGEMENT SYSTEM

**A Project Report**

Submitted in partial fulfillment of the requirements for the award of the degree

- **Submitted By:** ____________________________ (Roll No: ____________)
- **Guided By:** ____________________________
- **Department:** ____________________________
- **Institution:** ____________________________
- **Academic Year:** ____________________________

---

## Abstract

The **Electricity Bill Management System** is a self-contained web application developed exclusively in **Java (JDK 21)** using the built-in `com.sun.net.httpserver.HttpServer` API. Designed for a single electricity office running on a single computer, the application eliminates external frameworks, libraries, databases, and separate HTML or JavaScript files. All web interfaces are generated dynamically in Java, and all records—users, customers, tariff slabs, monthly bills, complaints, and activity logs—are persisted in plain-text CSV and log files.

The system provides role-separated portals for **Admin** and **Customer** users, secured with salted `PBKDF2WithHmacSHA256` password hashing, `HttpOnly; SameSite=Strict` session cookies, 15-minute account lockouts after 5 failed attempts, and HTML output escaping. Automated plain-Java testing (`TestRunner.java`) verified **44 out of 44** test cases across billing rules, security, role protection, and disk persistence.

---

## Table of Contents
1. Introduction
2. Requirements
3. System Design
4. Implementation
5. Testing and Results
6. Screenshots
7. Conclusion and Future Scope

---

## 1. Introduction

### 1.1 Background
Electricity billing in small or local offices is often managed through manual meter registers and hand-calculated paper bills. As the number of consumers grows, manual processes become error-prone and difficult to audit.

### 1.2 Problems with Manual Electricity Billing
- **Calculation Errors:** Applying multi-slab rates manually leads to frequent arithmetic mistakes.
- **Duplicate or Missing Bills:** Tracking monthly billing status on paper risks issuing duplicate bills for the same month.
- **No Anomaly Detection:** Sudden spikes in electricity consumption go unnoticed without automated historical comparison.
- **Weak Accountability:** Paper logs lack tamper-evident timestamps and role-based access control.
- **Slow Complaint Resolution:** Customer billing disputes are hard to track against specific bill IDs.

### 1.3 Objectives
- Build a pure-Java (JDK 21) web application accessible at `http://127.0.0.1:8080`.
- Separate **Admin** and **Customer** workflows with strong authentication and session security.
- Enforce strict billing rules using `BigDecimal` arithmetic and three-slab tariffs.
- Persist all application data reliably in local text/CSV files.

---

## 2. Requirements

### 2.1 Scope
- **Deployment Scope:** One electricity office, one computer, local browser access (`127.0.0.1:8080`).
- **Payment Scope:** Demo payment simulation only (records `PAID` status and provides a printable receipt).

### 2.2 Functional Requirements
- **Admin Features:**
  - View live dashboard summary cards (customers, unpaid/paid bills, total collected, open complaints).
  - Add customers (auto-assigned consumer number `C1002+` and one-time password), search, edit, unlock locked accounts, reset passwords, and delete customers (disabling their login).
  - Configure three-slab tariff rates (`4 / 6 / 8` default; old bills retain old rates).
  - Generate monthly bills from meter readings, view `>50%` high-usage alerts, and cancel the latest unpaid bill.
  - Review and resolve customer complaints with replies.
  - Inspect the password-free system activity log.
- **Customer Features:**
  - Log in securely, change password, and view personal bills (`My Bills`).
  - View detailed bill explanations (slab-by-slab calculation) and high-usage alerts.
  - Pay unpaid bills (demo payment) and open a printable receipt for paid bills.
  - Raise complaints on bills and read Admin replies.

### 2.3 Non-Functional Requirements
- **Security:** Salted PBKDF2 password hashes, `HttpOnly; SameSite=Strict` cookies, 15-minute lockout after 5 wrong tries, role checks (`403` on unauthorized access), and HTML escaping.
- **Reliability:** `synchronized` file I/O in `FileStore` so data survives server restarts.
- **Software Needed:** Java Development Kit (JDK) 21 and a modern web browser.

---

## 3. System Design

### 3.1 System Block Diagram

```mermaid
flowchart LR
    B["Web Browser<br/>(Admin / Customer)"] <-->|"HTTP 127.0.0.1:8080"| W["web<br/>LoginHandler, AdminHandler, CustomerHandler, WebHelper"]
    W -->|"Business Rules"| S["service<br/>AuthService, CustomerService, BillingService,<br/>ComplaintService, ActivityLog"]
    S -->|"Read / Write"| ST["storage<br/>FileStore"]
    ST <-->|"CSV & Logs"| D[("data/<br/>users.csv, customers.csv, bills.csv,<br/>tariff.csv, complaints.csv, activity.log")]
    M["model<br/>User (abstract), Admin, Customer, Bill, Tariff, Complaint"] -.-> W
    M -.-> S
```

### 3.2 Package & Class Structure

| Package | Class | Responsibility |
| :--- | :--- | :--- |
| `(default)` | `Main` | Binds `HttpServer` to `127.0.0.1:8080` and wires services and handlers. |
| `model` | `User` (abstract), `Admin`, `Customer` | User identity, role, salt, PBKDF2 hash, lockout state, and customer profile. |
| `model` | `Bill`, `Tariff`, `Complaint` | Billing snapshot, slab rate, and complaint/reply data objects. |
| `storage` | `FileStore` | Thread-safe (`synchronized`) UTF-8 file reading, writing, and appending. |
| `service` | `AuthService` | PBKDF2 hashing, first-run seeding (`admin`, `C1001`), 15-min lockout, password change/reset, unlock, and sessions. |
| `service` | `CustomerService` | Customer CRUD, auto consumer numbers, 10-digit phone validation, search, and login disabling on delete. |
| `service` | `BillingService` | Three-slab `BigDecimal` billing, meter/month/payment rules, cancellation, and `>50%` usage alerts. |
| `service` | `ComplaintService` | Complaint submission and Admin resolution replies. |
| `service` | `ActivityLog` | Timestamped audit logging (without passwords) to `activity.log`. |
| `web` | `LoginHandler`, `AdminHandler`, `CustomerHandler`, `WebHelper` | Server-side HTML generation, XSS escaping, cookie/form parsing, and role enforcement. |

### 3.3 Data Files
- `data/users.csv`: `ID, role, salt, password_hash, failed_attempts, locked_until, active`
- `data/customers.csv`: `consumer_number, name, address, phone`
- `data/bills.csv`: `bill_id, consumer_number, month, previous_reading, current_reading, units, rates_breakdown, amount, status, unusual_usage`
- `data/tariff.csv`: `slab_limit, rate`
- `data/complaints.csv`: `ID, bill_id, consumer_number, message, reply, status`
- `data/activity.log`: `time, user, action`

### 3.4 Worked Billing Example (`250` units at `4 / 6 / 8`)
- Slab 1 (`0–100` units @ `4.00`): `100 × 4.00 = 400.00`
- Slab 2 (`101–200` units @ `6.00`): `100 × 6.00 = 600.00`
- Slab 3 (`>200` units @ `8.00`): `50 × 8.00 = 400.00`
- **Total:** `1400.00`

---

## 4. Implementation

The application is implemented in pure Java (JDK 21) without external dependencies:
- **HTTP Server (`Main.java`):** Uses `com.sun.net.httpserver.HttpServer` bound to `127.0.0.1:8080`.
- **Authentication (`AuthService.java`):** Uses `SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")` (`65,536` iterations, `256`-bit key, `16`-byte `SecureRandom` salt) and `MessageDigest.isEqual` for constant-time hash comparison. On first run, initial passwords for `admin` and `C1001` are printed once in the terminal.
- **Billing Engine (`BillingService.java`):** Performs all currency arithmetic with `BigDecimal` (`RoundingMode.HALF_UP`), stores snapshotted slab breakdowns per bill so tariff edits never alter historical bills, blocks decreasing readings and future/duplicate months, allows cancelling only the latest `UNPAID` bill, and flags bills exceeding `1.5×` the customer's historical average.
- **Web Layer (`web/`):** Generates HTML5/CSS3 directly in Java strings, escapes all dynamic text via `WebHelper.escapeHtml`, and sets `HttpOnly; SameSite=Strict` on `SESSION_ID` cookies.

---

## 5. Testing and Results

Automated testing was performed using `test/TestRunner.java` (plain Java, no external test frameworks) compiled and run with JDK 21 (`javac 21.0.13.1`):

| Test Suite | Checks | Passed | Failed |
| :--- | :---: | :---: | :---: |
| Billing Rules (`250` units = `1400.00`, invalid readings, future/duplicate month, tariff snapshot, cancel, double pay) | 15 | 15 | 0 |
| Login & Lockout (PBKDF2, 5 wrong tries -> 15-min lock, unlock, change & reset password) | 10 | 10 | 0 |
| Role Access, Cookies, Summary Cards, HTML Escaping, Receipt & Delete | 14 | 14 | 0 |
| Data Persistence & Password-Free Activity Log | 5 | 5 | 0 |
| **Total** | **44** | **44** | **0** |

---

## 6. Screenshots

- **[Screenshot 1 Placeholder]:** Login Page (`http://127.0.0.1:8080/login`)
- **[Screenshot 2 Placeholder]:** Admin Dashboard with Summary Cards (`http://127.0.0.1:8080/admin`)
- **[Screenshot 3 Placeholder]:** Customer Management (Add, Search, Edit, Unlock, Reset PW, Delete)
- **[Screenshot 4 Placeholder]:** Bill Generation & Unusual Usage Alert (`http://127.0.0.1:8080/admin/bills`)
- **[Screenshot 5 Placeholder]:** Customer Bill Details, Slab Explanation & Demo Payment (`http://127.0.0.1:8080/customer/bill`)
- **[Screenshot 6 Placeholder]:** Printable Payment Receipt (`http://127.0.0.1:8080/customer/receipt`)
- **[Screenshot 7 Placeholder]:** `TestRunner` Console Output (`TOTAL PASSED: 44 | TOTAL FAILED: 0`)

---

## 7. Conclusion and Future Scope

### 7.1 Conclusion
The **Electricity Bill Management System** successfully meets all functional, security, and reliability goals using only Java (JDK 21) and plain-text file storage. All 44 automated tests pass without errors, confirming accurate `BigDecimal` slab billing, strong PBKDF2 authentication, role isolation, and reliable persistence across restarts.

### 7.2 Future Scope
- Integration with a real payment gateway (UPI / card checkout) for production use.
- Email or SMS notifications for newly generated bills and high-usage alerts.
- Multi-office deployment backed by a relational database if the system scales beyond a single office computer.
