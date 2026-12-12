Electricity Bill Management System (Java JDK 21)
================================================

A pure-Java web application built with com.sun.net.httpserver.HttpServer.
No external frameworks, libraries, databases, or separate HTML/JS files.

1. Requirements
---------------
- Java Development Kit (JDK) 21
- Any modern web browser

2. Compile the Application (PowerShell)
---------------------------------------
mkdir out -Force | Out-Null
& "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot\bin\javac.exe" -d out (Get-ChildItem -Path src -Filter *.java -Recurse | ForEach-Object { $_.FullName })

(If `javac` is already on your PATH, you can simply run `javac -d out ...`.)

3. Run the Web Server
---------------------
& "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot\bin\java.exe" -cp out Main

- On the very first run, the terminal prints the one-time passwords for `admin` and `C1001`.
- Open http://127.0.0.1:8080 in your browser.
- All data is saved inside the `data/` folder.

4. Run the Plain-Java Test Suite
--------------------------------
mkdir out-test -Force | Out-Null
& "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot\bin\javac.exe" -cp out -d out-test test\TestRunner.java
& "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot\bin\java.exe" -cp "out;out-test" TestRunner
