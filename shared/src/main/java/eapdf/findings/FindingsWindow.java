package eapdf.findings;

import eapdf.findings.FindingsReport.Row;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.KeyStroke;

/** Shared Creator and Validator report in message order. */
public final class FindingsWindow {
    private static final String REPORT_START = """
        <html><head><style>
        body { font-family: sans-serif; font-size: 14px; margin: 18px 22px; color: #1a2d32; }
        h1 { font-family: serif; font-weight: bold; font-size: 28px; margin: 3px 0 5px; }
        p { margin: 0; }
        .context { color: #526461; font-size: 13px; }
        .item { padding-top: 11px; }
        .subject { color: #3c5050; }
        .summary { font-size: 15px; margin-top: 5px; }
        .diagnostic { margin: 5px 0 9px 10px; color: #4b5c5d; font-size: 12px; }
        .code { color: #325956; font-family: monospace; font-size: 11px; }
        .divider { border-top: 1px solid #d5dfdc; font-size: 1px; margin: 7px 0 3px; }
        </style></head><body>
        """;

    private FindingsWindow() {}

    public static void show(JFrame owner, String filename, String status, int total, List<Row> rows,
                            Consumer<JDialog> downloadReport) {
        var dialog = new JDialog(owner, "Conversion Findings", true);
        var report = new JEditorPane();
        report.putClientProperty(JEditorPane.W3C_LENGTH_UNITS, Boolean.TRUE);
        report.setContentType("text/html");
        report.setEditable(false);
        report.setText(html(filename, status, total, rows));
        report.setCaretPosition(0);
        report.getAccessibleContext().setAccessibleName("Conversion findings report");

        var download = new JButton("Download report…");
        download.setFont(download.getFont().deriveFont(15f));
        download.addActionListener(event -> downloadReport.accept(dialog));
        var close = new JButton("Close");
        close.setFont(close.getFont().deriveFont(15f));
        close.addActionListener(event -> dialog.dispose());
        var actions = new JPanel(new BorderLayout());
        actions.setBorder(BorderFactory.createEmptyBorder(11, 22, 11, 22));
        actions.add(download, BorderLayout.WEST);
        actions.add(close, BorderLayout.EAST);
        var footer = new JPanel(new BorderLayout());
        footer.add(new JSeparator(), BorderLayout.NORTH);
        footer.add(actions, BorderLayout.CENTER);

        var scroll = new JScrollPane(report);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        var panel = new JPanel(new BorderLayout());
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);
        var screen = owner.getGraphicsConfiguration();
        var bounds = screen.getBounds();
        var insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        int width = Math.max(1, bounds.width - insets.left - insets.right - 46);
        int height = Math.max(1, bounds.height - insets.top - insets.bottom - 64);
        panel.setPreferredSize(new Dimension(Math.min(880, width),
                Math.min(rows.isEmpty() ? 245 : rows.size() == 1 ? 380 : 630, height)));
        dialog.setContentPane(panel);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.getRootPane().registerKeyboardAction(event -> dialog.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(Math.min(540, dialog.getWidth()), Math.min(320, dialog.getHeight())));
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private static String html(String filename, String status, int total, List<Row> rows) {
        var html = new StringBuilder(REPORT_START);
        if (!filename.isBlank()) html.append("<p class='context'>").append(escape(filename)).append("</p>");
        html.append("<h1>Conversion findings</h1><p class='context'>");
        if (!rows.isEmpty()) {
            html.append(FindingsReport.countLabel(total));
            if (!status.isBlank()) html.append(" &middot; ");
        }
        html.append(escape(status)).append("</p>");
        if (total > rows.size()) html.append("<p class='context'>")
                .append("Showing the first %,d findings. The download contains all %,d.".formatted(rows.size(), total))
                .append("</p>");

        for (var message : FindingsReport.messages(rows)) {
            var location = message.location();
            html.append("<div class='divider'>&nbsp;</div>")
                .append("<table class='item' width='100%' cellspacing='0' cellpadding='0'><tr><td valign='top'>");
            if (!location.filename().isBlank()) {
                html.append("<b>").append(escape(location.filename())).append("</b>");
                if (!location.subjectLabel().isBlank()) html.append(" &middot; ");
            }
            html.append("<span class='subject'>").append(escape(location.subjectLabel())).append("</span></td>");
            if (!location.pageLabel().isBlank()
                    || (!location.document().isBlank() && !location.document().equals(filename))) {
                html.append("<td class='context' valign='top' align='right'>")
                    .append(location.pageLabel().replace(" ", "&nbsp;"));
                if (!location.document().isBlank() && !location.document().equals(filename)) {
                    if (!location.pageLabel().isBlank()) html.append("<br>");
                    html.append(escape(location.document()));
                }
                html.append("</td>");
            }
            html.append("</tr></table>");
            for (Row row : message.findings()) {
                html.append("<p class='summary'>").append(escape(row.summary())).append("</p>")
                    .append("<p class='diagnostic'><span class='code'>").append(escape(row.code()))
                    .append("</span><br>").append(escape(row.details()).replace("\n", "<br>")).append("</p>");
            }
        }
        return html.append("</body></html>").toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
