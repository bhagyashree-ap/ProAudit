<h1>ProAudit - Offline Expense Tracker built with Java<br></h1>

<h2>About:<br></h2>
ProAudit is a Java Swing desktop application for tracking personal expenses offline. It stores data securely in a local SQLite database and provides interactive charts for clear financial insights.<br>

<h2>Tech Stack:<br></h2>
•	Java<br>
•	Java Swing<br>
•	SQLite (JDBC)<br>
•	JFreeChart<br>
•	JCalendar<br>

<h2>Database Schema:<br></h2>
Database: expenses.db<br>
Table: expenses<br>
Field	Type - Description<br>
id - INTEGER (PK)<br>
date - TEXT<br>
amount - REAL<br>
category - TEXT<br>
notes -	TEXT<br>
month	- INTEGER<br>
year - INTEGER<br>

<h2>Project Structure:<br></h2>
ProAudit/<br>
├── ProAudit.java<br>
├── ProAuditApp.java<br>
├── DBHelper.java<br>
├── expenses.db<br>
├── sqlite-jdbc-3.51.1.1-SNAPSHOT.jar<br>
├── jfreechart-1.5.4.jar<br>
├── jcommon-1.0.24.jar<br>
└── jcalendar-1.4.jar<br>

<h2>Setup & Run:<br></h2>
<h4>Prerequisites:<br></h4>
•	Java JDK 17+<br>
•	VS Code / Eclipse<br>
•	macOS / Linux / Windows<br>

<h4>Compile:<br></h4>
<h5>macOS / Linux:<br></h5>
javac -cp ".:sqlite-jdbc-3.51.1.1-SNAPSHOT.jar:jfreechart-1.5.4.jar:jcommon-1.0.24.jar:jcalendar-1.4.jar" *.java<br>

<h5>Windows:<br></h5>
javac -cp ".;sqlite-jdbc-3.51.1.1-SNAPSHOT.jar;jfreechart-1.5.4.jar;jcommon-1.0.24.jar;jcalendar-1.4.jar" *.java<br>

<h4>Run:<br></h4>
<h5>macOS / Linux:<br></h5>
java -cp ".:sqlite-jdbc-3.51.1.1-SNAPSHOT.jar:jfreechart-1.5.4.jar:jcommon-1.0.24.jar:jcalendar-1.4.jar" ProAudit<br>

<h5>Windows:<br></h5>
java -cp ".;sqlite-jdbc-3.51.1.1-SNAPSHOT.jar;jfreechart-1.5.4.jar;jcommon-1.0.24.jar;jcalendar-1.4.jar" ProAudit<br>

<h2>Application Flow:<br></h2>
•	File Menu: Import CSV, Export CSV, Reset IDs, Exit<br>
•	Expense Entry: Date → Category → Amount → Notes → Submit<br>
•	Table: Search, sort, delete, double click to edit<br>
•	Charts Tab: Pie / Daily / Monthly trend chart<br>
•	Insights Bar: Total expenses<br>
