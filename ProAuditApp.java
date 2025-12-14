import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public class ProAuditApp {
    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel");
        } catch (Exception e) {
            System.err.println("Failed to set Nimbus look and feel: " + e.getMessage());
        }

        SwingUtilities.invokeLater(() -> {
            ProAudit app = new ProAudit();
            app.setVisible(true);
        });
    }
}