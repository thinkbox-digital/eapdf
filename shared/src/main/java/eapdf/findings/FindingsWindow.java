package eapdf.findings;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.table.TableModel;

/** Shared Creator and Validator layout for plain-language results and technical details. */
public final class FindingsWindow {
    private FindingsWindow() {}

    public static void show(JFrame owner, String description, TableModel model, IntFunction<String> technicalAt,
                            Consumer<JDialog> downloadReport) {
        var dialog = new JDialog(owner, "Conversion Findings", true);
        var font = new JLabel().getFont().deriveFont(19f);
        var info = new JLabel("<html>" + escape(description) + "</html>");
        info.setFont(font);

        var table = new JTable(model);
        table.setFont(font);
        table.getTableHeader().setFont(font.deriveFont(Font.BOLD, 18f));
        table.setRowHeight(78);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(625);
        table.getColumnModel().getColumn(1).setPreferredWidth(260);
        table.getColumnModel().getColumn(2).setPreferredWidth(240);
        var cell = new JTextArea();
        cell.setFont(font);
        cell.setLineWrap(true);
        cell.setWrapStyleWord(true);
        cell.setMargin(new java.awt.Insets(6, 8, 6, 8));
        table.setDefaultRenderer(Object.class, (view, value, selected, focused, row, column) -> {
            String text = value == null ? "" : value.toString();
            cell.setText(text);
            cell.setToolTipText(text.isBlank() ? null : text);
            cell.setBackground(selected ? view.getSelectionBackground() : view.getBackground());
            cell.setForeground(selected ? view.getSelectionForeground() : view.getForeground());
            return cell;
        });
        var detail = new JTextArea(6, 68);
        detail.setFont(font.deriveFont(18f));
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setMargin(new java.awt.Insets(8, 10, 8, 10));
        table.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting()) return;
            int selected = table.getSelectedRow();
            detail.setText(selected < 0 ? "" : technicalAt.apply(table.convertRowIndexToModel(selected)));
            detail.setCaretPosition(0);
        });
        var technical = new JScrollPane(detail);
        technical.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createEtchedBorder(), "Technical description", 0, 0, font.deriveFont(Font.BOLD, 18f)));
        technical.setVisible(false);
        var content = new JPanel(new BorderLayout(8, 8));
        content.add(new JScrollPane(table), BorderLayout.CENTER);
        content.add(technical, BorderLayout.SOUTH);

        var showTechnical = new JToggleButton("Technical details");
        showTechnical.setEnabled(model.getRowCount() > 0);
        showTechnical.addActionListener(event -> {
            technical.setVisible(showTechnical.isSelected());
            content.revalidate();
            content.repaint();
        });
        var download = new JButton("Download…");
        download.addActionListener(event -> downloadReport.accept(dialog));
        var close = new JButton("Close");
        close.addActionListener(event -> dialog.dispose());
        var actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        for (var button : java.util.List.of(showTechnical, download, close)) {
            button.setFont(font.deriveFont(18f));
            actions.add(button);
        }
        var panel = new JPanel(new BorderLayout(12, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
        panel.add(info, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        panel.add(actions, BorderLayout.SOUTH);
        var screen = owner.getGraphicsConfiguration();
        var bounds = screen.getBounds();
        var insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        panel.setPreferredSize(new Dimension(
            Math.min(1230, Math.max(250, bounds.width - insets.left - insets.right - 55)),
            Math.min(760, Math.max(220, bounds.height - insets.top - insets.bottom - 80))));
        dialog.setContentPane(panel);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.getRootPane().setDefaultButton(close);
        if (model.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
