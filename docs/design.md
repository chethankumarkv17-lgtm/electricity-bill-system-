# Electricity Bill Management System — Phase 2: System Design

## 1. Block Diagram

```mermaid
flowchart LR
    B["Web Browser<br/>(Admin / Customer)"] <-->|"HTTP 127.0.0.1:8080"| W["web<br/>LoginHandler, AdminHandler, CustomerHandler, WebHelper"]
    W -->|"Business Rules"| S["service<br/>AuthService, CustomerService, BillingService,<br/>ComplaintService, ActivityLog"]
    S -->|"Read / Write"| ST["storage<br/>FileStore"]
    ST <-->|"CSV & Logs"| D[("data/<br/>users.csv, customers.csv, bills.csv,<br/>tariff.csv, complaints.csv, activity.log")]
    M["model<br/>User (abstract), Admin, Customer, Bill, Tariff, Complaint"] -.-> W
    M -.-> S
```

---

## 2. Classes and Jobs

| Package | Class | Job |
| :--- | :--- | :--- |
| `(default)` | `Main` | Starts `HttpServer` on `127.0.0.1:8080` and wires services and handlers. |
| `model` | `User` (abstract) | Holds shared user ID, role, salt, PBKDF2 hash, failed attempts, lockout time, and active flag. |
| `model` | `Admin` | Extends `User` for Admin role (`/admin`). |
| `model` | `Customer` | Extends `User` for Customer role (`/customer`) plus consumer profile (`name`, `address`, `phone`). |
| `model` | `Bill` | Holds meter readings, units, snapshotted slab breakdown, `BigDecimal` amount, status, and alert flag. |
| `model` | `Tariff` | Holds a slab's upper unit limit and `BigDecimal` rate. |
| `model` | `Complaint` | Holds complaint ID, bill ID, consumer number, message, admin reply, and status. |
| `service` | `AuthService` | PBKDF2 hashing, first-run seeding (`admin`, `C1001`), 15-min lockout, session cookies, and user disabling. |
| `service` | `CustomerService` | Add (auto next consumer number), search, edit, and delete customers with validation. |
| `service` | `BillingService` | Three-slab `BigDecimal` billing, rules enforcement, cancellation, demo payment, and usage alerts. |
| `service` | `ComplaintService` | Save customer complaints and store admin replies/resolutions. |
| `service` | `ActivityLog` | Append timestamped actions (without passwords) to `activity.log`. |
| `storage` | `FileStore` | Thread-safe (`synchronized`) reading, writing, and appending of text files in `data/`. |
| `web` | `LoginHandler`, `AdminHandler`, `CustomerHandler`, `WebHelper` | Generate HTML pages in Java, escape output, parse forms, and enforce role access. |

---

## 3. Data Files and Fields

| File | Fields |
| :--- | :--- |
| `users.csv` | `ID, role, salt, password_hash, failed_attempts, locked_until, active` |
| `customers.csv` | `consumer_number, name, address, phone` |
| `bills.csv` | `bill_id, consumer_number, month, previous_reading, current_reading, units, rates_breakdown, amount, status, unusual_usage` |
| `tariff.csv` | `slab_limit, rate` |
| `complaints.csv` | `ID, bill_id, consumer_number, message, reply, status` |
| `activity.log` | `time, user, action` |

---

## 4. Screen Flow

### Admin
`Login (/login) → Dashboard (/admin) → Customers (/admin/customers), Bills (/admin/bills), Tariff (/admin/tariff), Complaints (/admin/complaints), or Activity Log (/admin/logs)`

### Customer
`Login (/login) → My Bills (/customer) → Bill Details (/customer/bill?id=...) → Demo Pay (/customer/pay) or Raise Complaint (/customer/complaint)`

---

## 5. Billing Rules & Worked Example

### Rules
1. `Units = Current Reading − Previous Reading` (cannot be negative; current reading cannot be lower than previous).
2. No future billing month (month cannot be after the current month) and only one active bill per customer per month.
3. A `PAID` bill cannot be paid again.
4. Only the latest `UNPAID` bill for a customer can be cancelled.
5. Old bills keep their original snapshotted rates even if the Admin updates `tariff.csv` later.
6. An **Unusual Usage Alert** is flagged when units exceed **50% above** the customer's historical average.

### Worked Example (`250` units at default rates `4 / 6 / 8`)
- **Slab 1 (0–100 units @ `4.00`):** `100 × 4.00 = 400.00`
- **Slab 2 (101–200 units @ `6.00`):** `100 × 6.00 = 600.00`
- **Slab 3 (>200 units @ `8.00`):** `50 × 8.00 = 400.00`
- **Total Bill Amount:** `400.00 + 600.00 + 400.00 = 1400.00`
