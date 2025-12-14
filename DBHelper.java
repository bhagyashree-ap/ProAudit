import java.sql.*;

public class DBHelper {

    private static final String DB_URL = "jdbc:sqlite:expenses.db";

    public static Connection connect() throws SQLException {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver not found", e);
        }
        return DriverManager.getConnection(DB_URL);
    }

    public static void initialize() {
        try (Connection conn = connect();
             Statement stmt = conn.createStatement()) {

            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS expenses (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "date TEXT, " +
                "amount REAL, " +
                "category TEXT, " +
                "notes TEXT, " +
                "month INTEGER, " +
                "year INTEGER)"
            );

        } catch (SQLException e) {
            System.err.println("DB init failed: " + e.getMessage());
        }
    }
}