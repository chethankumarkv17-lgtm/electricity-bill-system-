# Electricity Bill Management System — Phase 6: Testing & Results

## 1. Test Environment
- **JDK:** Eclipse Temurin JDK 21 (`javac 21.0.13.1`)
- **Test Runner:** `test/TestRunner.java` (plain Java, zero external libraries)
- **Command Run:**
  ```powershell
  javac -d out (Get-ChildItem -Path src -Filter *.java -Recurse | ForEach-Object { $_.FullName })
  javac -cp out -d out-test test\TestRunner.java
  java -cp "out;out-test" TestRunner
  ```

---

## 2. Real Test Results

| Category | Checks | Passed | Failed |
| :--- | :---: | :---: | :---: |
| 1. Billing Rules (`4/6/8` slabs, `250` units = `1400.00`, future/duplicate/cancel/pay) | 15 | 15 | 0 |
| 2. Login, 15-Min Lockout, Unlock, Change/Reset Password & Session Expiry | 12 | 12 | 0 |
| 3. Role Access, CSRF, Path Traversal, Body Limit, Headers, HTML Escaping, Receipt, Delete, Email Sign-Up & Demo Google | 27 | 27 | 0 |
| 4. Saved Data Persistence & Password-Free Activity Log | 5 | 5 | 0 |
| **Total** | **59** | **59** | **0** |

**Final Result:** `TOTAL PASSED: 59 | TOTAL FAILED: 0` (Exit code `0`)
