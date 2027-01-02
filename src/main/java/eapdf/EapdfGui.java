package eapdf;

import com.google.gson.Gson;
import eapdf.dialog.KdeFileDialog;
import eapdf.dialog.KdeSwingDialog;
import eapdf.findings.ConversionWarningText;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Desktop;
import java.awt.FileDialog;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;

public class EapdfGui {
  private static final java.util.regex.Pattern JAVA_FAILURE = java.util.regex.Pattern.compile(
      "^(?:Exception in thread \"[^\"]+\" |Caused by: )([\\w.$]+)(?::\\s*(.*))?$");
  private final JFrame frame = new JFrame("ThinkBox EMailToPDF GUI");
  private final boolean largeText;
  private final Consumer<FileDialog> showFileDialog;
  private final FolderPicker folderPicker;
  private final boolean useKdeDialog;
  private final JTextArea logArea = new JTextArea();
  private final JTextArea summaryArea = new JTextArea();
  private final JProgressBar progressBar = new JProgressBar();
  private final JTabbedPane messageTabs = new JTabbedPane();
  private final JLabel statusLabel = new JLabel("Ready");
  private final GuiLog.ProgressStatus progressStatus = new GuiLog.ProgressStatus();
  private final Timer progressRefresh = new Timer(GuiLog.PROGRESS_REFRESH_MILLIS, event -> refreshProgress());
  private final JButton stopButton = new JButton("Stop");
  private final JButton openOutputButton = new JButton("Open output folder");
  private final JButton findingsButton = new JButton("Conversion Findings");
  private final GuiConversionFindings findings = new GuiConversionFindings();
  private final JLabel outputLabel = new JLabel(" ");
  private Path lastOutputDirectory;
  private final List<JButton> runButtons = new ArrayList<>();
  private GuiConversionProcess conversionProcess;
  private SwingWorker<Path, Void> pendingFolder;

  private boolean stopRequested() { return conversionProcess != null && conversionProcess.stopRequested(); }
  private boolean running;
  private String runningStatus;
  private boolean closeRequested;
  private String lastRunError;
  private boolean conversionLimitations;
  private final Path launchDirectory = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();

  @FunctionalInterface
  interface FolderPicker {
    Path choose(JFrame owner, String title, Path initialDirectory) throws IOException, InterruptedException;
  }

  public EapdfGui() {
    this(false);
  }

  private EapdfGui(boolean largeText) {
    this(largeText, dialog -> dialog.setVisible(true), NativeFolderDialog::choose, KdeFileDialog.isKdeSession());
  }

  EapdfGui(Consumer<FileDialog> showFileDialog, FolderPicker folderPicker) {
    this(false, showFileDialog, folderPicker, false);
  }

  private EapdfGui(boolean largeText, Consumer<FileDialog> showFileDialog, FolderPicker folderPicker, boolean useKdeDialog) {
    this.largeText = largeText;
    this.showFileDialog = showFileDialog;
    this.folderPicker = folderPicker;
    this.useKdeDialog = useKdeDialog;
  }

  public static void main(String[] args) {
    launch(false);
  }

  public static final class LargeText {
    private LargeText() {}

    public static void main(String[] args) {
      launch(true);
    }
  }

  private static void launch(boolean largeText) {
    SwingUtilities.invokeLater(() -> {
      try {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
      } catch (Exception ignored) {
      }
      if (largeText) {
        var defaults = UIManager.getDefaults();
        for (Object key : new ArrayList<>(defaults.keySet())) {
          if (key instanceof String name && name.endsWith(".font") && defaults.getFont(key) instanceof Font font) {
            UIManager.put(key, new FontUIResource(font.deriveFont(Font.PLAIN, font.getSize2D() * 1.75f)));
          }
        }
      }
      new EapdfGui(largeText).show();
    });
  }

  void show() {
    frame.setTitle("ThinkBox EMailToPDF GUI " + Common.projectVersion());
    frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
    frame.addWindowListener(new WindowAdapter() {
      @Override
      public void windowClosing(WindowEvent event) {
        if (pendingFolder != null) {
          pendingFolder.cancel(true);
          return;
        }
        if (running) {
          closeRequested = true;
          stopActiveProcess();
        } else {
          frame.dispose();
          System.exit(0);
        }
      }
    });
    frame.setLayout(new BorderLayout(12, 12));
    frame.getRootPane().setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

    JPanel top = new JPanel(new BorderLayout(12, 12));
    top.add(buildHeader(), BorderLayout.NORTH);
    top.add(buildTabs(), BorderLayout.CENTER);

    Dimension minimumSize = largeText ? new Dimension(780, 580) : new Dimension(1200, 955);
    if (largeText) {
      JPanel content = new ConverterScrollPanel();
      content.add(top, BorderLayout.NORTH);
      content.add(buildLogPanel(), BorderLayout.CENTER);
      JScrollPane scroll = new JScrollPane(content);
      scroll.setBorder(BorderFactory.createEmptyBorder());
      frame.add(scroll, BorderLayout.CENTER);
    } else {
      frame.add(top, BorderLayout.NORTH);
      frame.add(buildLogPanel(), BorderLayout.CENTER);
      frame.setMinimumSize(minimumSize);
    }
    addMissingTooltips(frame.getContentPane(), "Conversion options");
    frame.pack();
    var screen = frame.getGraphicsConfiguration().getBounds();
    var screenInsets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(frame.getGraphicsConfiguration());
    int availableWidth = screen.width - screenInsets.left - screenInsets.right;
    int availableHeight = screen.height - screenInsets.top - screenInsets.bottom;
    frame.setMinimumSize(new Dimension(Math.min(minimumSize.width, availableWidth),
        Math.min(minimumSize.height, availableHeight)));
    frame.setSize(Math.min((int)Math.round(frame.getWidth() * 1.2), availableWidth),
        Math.min((int)Math.round(frame.getHeight() * 1.2), availableHeight));
    frame.setLocationRelativeTo(null);
    frame.setVisible(true);
  }

  private static final class ConverterScrollPanel extends JPanel implements Scrollable {
    ConverterScrollPanel() {
      super(new BorderLayout(12, 12));
    }

    @Override public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
      return 24;
    }

    @Override public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
      return Math.max(24, visibleRect.height - 24);
    }

    @Override public boolean getScrollableTracksViewportWidth() {
      return true;
    }

    @Override public boolean getScrollableTracksViewportHeight() {
      return getParent() instanceof JViewport viewport && viewport.getHeight() >= getPreferredSize().height;
    }
  }

  private JPanel buildHeader() {
    JPanel panel = new JPanel();
    panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

    JLabel title = new JLabel("EA-PDF Desktop Converter");
    title.setFont(largeText ? title.getFont().deriveFont(Font.PLAIN, 38f)
        : title.getFont().deriveFont(Font.BOLD, 24f));
    panel.add(title);
    panel.add(Box.createVerticalStrut(4));
    String tagline = "Authentic email archives—with original content, structured metadata, and provenance preserved for the future.";
    if (largeText) {
      JTextArea subtitle = new JTextArea(tagline, 2, 0);
      subtitle.setFont(title.getFont().deriveFont(23f));
      subtitle.setEditable(false);
      subtitle.setFocusable(false);
      subtitle.setOpaque(false);
      subtitle.setLineWrap(true);
      subtitle.setWrapStyleWord(true);
      subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
      panel.add(subtitle);
    } else {
      JLabel subtitle = new JLabel(tagline);
      subtitle.setFont(subtitle.getFont().deriveFont(14f));
      panel.add(subtitle);
    }
    return panel;
  }

  private JTabbedPane buildTabs() {
    JTabbedPane tabs = new JTabbedPane() {
      @Override public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        Component selected = getSelectedComponent();
        if (selected != null) {
          int tallest = 0;
          for (int i = 0; i < getTabCount(); i++) tallest = Math.max(tallest, getComponentAt(i).getPreferredSize().height);
          size.height += selected.getPreferredSize().height - tallest;
        }
        return size;
      }
    };
    tabs.addChangeListener(event -> { tabs.revalidate(); if (tabs.getParent() != null) tabs.getParent().revalidate(); });
    tabs.addTab("Local Email", topAligned(buildLocalPanel()));
    tabs.addTab("Gmail", topAligned(buildGmailPanel()));
    return tabs;
  }

  private JPanel topAligned(JPanel content) {
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(content, BorderLayout.NORTH);
    return panel;
  }

  private JPanel buildLogPanel() {
    JPanel panel = new JPanel(new BorderLayout(8, 8));
    panel.setBorder(BorderFactory.createTitledBorder("Conversion"));

    logArea.setEditable(false);
    logArea.setLineWrap(true);
    logArea.setWrapStyleWord(true);
    summaryArea.setEditable(false);
    summaryArea.setLineWrap(true);
    summaryArea.setWrapStyleWord(true);

    JPanel controls = new JPanel(new BorderLayout(8, 4));
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    stopButton.setToolTipText("Stop the active conversion; unfinished output is not published.");
    stopButton.setEnabled(false);
    stopButton.addActionListener(e -> stopActiveProcess());
    actions.add(stopButton);
    openOutputButton.setToolTipText("Open the most recent conversion output directory.");
    openOutputButton.setEnabled(false);
    openOutputButton.addActionListener(e -> openOutputFolder());
    actions.add(openOutputButton);
    findingsButton.setEnabled(false);
    findingsButton.addActionListener(event -> findings.show(frame));
    actions.add(findingsButton);
    int progressHeight = largeText ? progressBar.getFontMetrics(progressBar.getFont()).getHeight() + 4 : 18;
    progressBar.setPreferredSize(new Dimension(120, progressHeight));
    progressBar.setStringPainted(true);
    progressBar.setString("0/?");
    actions.add(progressBar);
    controls.add(actions, BorderLayout.CENTER);
    controls.add(new JLabel("Version " + Common.projectVersion()), BorderLayout.EAST);
    controls.add(statusLabel, BorderLayout.SOUTH);

    JScrollPane logScroll = new JScrollPane(logArea);
    logScroll.setPreferredSize(new Dimension(960, 250));

    panel.add(controls, BorderLayout.NORTH);
    messageTabs.addTab("Summary", new JScrollPane(summaryArea));
    messageTabs.addTab("Details", logScroll);
    panel.add(messageTabs, BorderLayout.CENTER);
    panel.add(outputLabel, BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildLocalPanel() {
    JPanel panel = new JPanel(new GridBagLayout());
    panel.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
    GridBagConstraints gc = defaultConstraints();

    JTextField inputField = new JTextField("", 42);
    inputField.setToolTipText("Choose an EML, MSG, PST or MBOX file, or a folder.");
    JTextField outDirField = new JTextField("", 42);
    JComboBox<Choice> profileBox = new JComboBox<>(new Choice[] {
        new Choice("One PDF per email (s, default)", "", false, false),
        new Choice("One PDF per email, omit originals (si)", "", false, true),
        new Choice("One archive PDF (2+ emails) (m)", "m", true, false),
        new Choice("One archive PDF (2+ emails), omit originals (mi)", "mi", true, false),
        new Choice("Folder collection (c)", "c", true, false),
        new Choice("Folder collection, omit originals (ci)", "ci", true, false)
    });
    RunConfigControls configControls = buildRunConfigControls();

    JButton inputFile = new JButton("File…");
    inputFile.setToolTipText("Choose an EML, MSG, PST or MBOX file.");
    inputFile.addActionListener(event -> chooseFile(inputField, "Open Email File", true));
    JButton inputFolder = new JButton("Folder…");
    inputFolder.setToolTipText("Choose a folder of email files.");
    inputFolder.addActionListener(event -> chooseFolder(inputField, "Choose Input Folder"));
    addPathRow(panel, gc, 0, "Input file or folder", inputField, inlinePanel(inputFile, inputFolder));
    addPathRow(panel, gc, 1, "Output directory (required)", outDirField,
        e -> chooseFolder(outDirField, "Choose Output Folder", inputField));
    addRow(panel, gc, 2, "Output format", buildProfilePicker(profileBox, true));

    JCheckBox embedMailbox = new JCheckBox("Embed source mailbox");
    embedMailbox.setToolTipText("Embed the original PST or MBOX file in m and c profiles only. The resulting PDF may be extremely large.");
    Runnable updateMailbox = () -> {
      Choice profile = (Choice) profileBox.getSelectedItem();
      String input = inputField.getText().trim();
      boolean eligible = false;
      if (profile != null && EmailToPDFA.supportsSourceMailbox(profile.code) && !input.isEmpty()) {
        try {
          Path path = Path.of(input);
          eligible = Files.isDirectory(path) || EmailToPDFA.isMailbox(path);
        } catch (java.nio.file.InvalidPathException ignored) {}
      }
      embedMailbox.setEnabled(eligible);
      if (!eligible) embedMailbox.setSelected(false);
    };
    profileBox.addActionListener(event -> updateMailbox.run());
    inputField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
      public void insertUpdate(javax.swing.event.DocumentEvent event) { updateMailbox.run(); }
      public void removeUpdate(javax.swing.event.DocumentEvent event) { updateMailbox.run(); }
      public void changedUpdate(javax.swing.event.DocumentEvent event) { updateMailbox.run(); }
    });
    addRow(panel, gc, 3, "", embedMailbox);
    JButton runButton = new JButton("Convert Local Input");
    runButton.setToolTipText("Convert the selected local email source using the profile and feature options above.");
    runButtons.add(runButton);
    profileBox.setSelectedIndex(0);

    runButton.addActionListener(e -> {
      String input = inputField.getText().trim();
      String outDir = outDirField.getText().trim();
      if (input.isBlank()) {
        showError("Choose a local email file or folder.");
        return;
      }
      try {
        if (!Files.isReadable(Paths.get(input))) {
          showError("That input cannot be read. Choose an existing email file or folder.");
          return;
        }
      } catch (java.nio.file.InvalidPathException ex) {
        showError("That input path is not valid. Choose an email file or folder.");
        return;
      }
      if (!requireOutputDirectory(outDirField)) return;
      List<String> args = new ArrayList<>();
      args.add("--out");
      args.add(outDir);
      args.add("--jobs");
      args.add("4");

      Choice choice = (Choice) profileBox.getSelectedItem();
      if (choice != null && choice.archiveMode) {
        args.add("--archive-profile");
        args.add(choice.code);
        if (embedMailbox.isSelected()) args.add("--embed-source-mailbox");
      } else if (choice != null && choice.omitSource) {
        args.add("--omit-source");
      }
      args.add(input);
      runJavaMain("Local Email", "eapdf.EmailToPDFA", args, configControls.snapshot(), null);
    });

    addRunRow(panel, gc, 4, runButton);
    addRow(panel, gc, 5, "Optional settings", buildRunConfigPanel(configControls));
    return panel;
  }

  private JPanel buildProfilePicker(JComboBox<Choice> choices, boolean localInput) {
    choices.setToolTipText("Choose single-message PDFs, a combined archive, or a collection. Isolated profiles omit original source assets.");
    JPanel picker = new JPanel(new BorderLayout(0, 4));
    JTextArea description = new JTextArea(4, 52);
    description.setName("profileDescription");
    description.setEditable(false);
    description.setFocusable(false);
    description.setOpaque(false);
    description.setLineWrap(true);
    description.setWrapStyleWord(true);
    description.setFont(UIManager.getFont("Label.font").deriveFont(Font.PLAIN));
    if (largeText) {
      description.setMinimumSize(new Dimension(0, description.getPreferredSize().height));
    }
    Runnable update = () -> {
      Choice choice = (Choice) choices.getSelectedItem();
      if (choice == null) return;
      String kept = localInput ? "Keeps source emails or exported mailbox messages, folder information, and attachment contents."
          : "Keeps downloaded emails and attachment contents.";
      String omitted = "Omits source emails and attachment contents. Names, addresses, message text, metadata, and inline images can still appear.";
      String text;
      if (choice.code.equals("c") || choice.code.equals("ci")) {
        text = "Stores separate email PDFs inside one collection. "
            + (choice.code.equals("ci") ? omitted : kept);
      } else if (choice.archiveMode) {
        text = "Combines at least two emails into one readable document. "
            + (choice.code.equals("mi") ? omitted : kept);
      } else if (choice.omitSource) {
        text = "Creates one PDF per email. " + omitted;
      } else {
        text = "Creates one PDF per email. " + kept;
      }
      description.setText(text);
      description.setCaretPosition(0);
    };
    choices.addActionListener(event -> update.run());
    update.run();
    picker.add(choices, BorderLayout.NORTH);
    picker.add(description, BorderLayout.CENTER);
    return picker;
  }

  private JPanel buildGmailPanel() {
    JPanel panel = new JPanel(new GridBagLayout());
    panel.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
    GridBagConstraints gc = defaultConstraints();

    JTextField userField = new JTextField("", 24);
    JTextField credentialsField = new JTextField("", 42);
    JTextField tokenDirField = new JTextField("", 42);
    JCheckBox rememberGmailSignIn = new JCheckBox("Remember Gmail sign-in (encrypted)");
    JTextField folderField = new JTextField("", 24);
    JTextField outDirField = new JTextField("", 42);
    JComboBox<Choice> profileBox = new JComboBox<>(new Choice[] {
        new Choice("One PDF per email (s, default)", "", false, false),
        new Choice("One PDF per email, omit originals (si)", "", false, true),
        new Choice("One archive PDF (2+ emails) (m)", "m", true, false),
        new Choice("One archive PDF (2+ emails), omit originals (mi)", "mi", true, false),
        new Choice("Folder collection (c)", "c", true, false),
        new Choice("Folder collection, omit originals (ci)", "ci", true, false)
    });
    JCheckBox unreadOnlyBox = new JCheckBox("Unread only");
    JSpinner limitSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 100000, 1));
    RunConfigControls configControls = buildRunConfigControls();
    userField.setToolTipText("Gmail account email address, or leave blank to use the account you authorize in the browser.");
    credentialsField.setToolTipText("Select the Google OAuth client credentials JSON file for this application.");
    tokenDirField.setToolTipText("Used when Remember Gmail sign-in is checked or EAPDF_GMAIL_TOKEN_PASSWORD is set in the launch environment. Leave blank to use .gmail_token_store in your home directory.");
    rememberGmailSignIn.setToolTipText("Enter a password at run time to store and reuse encrypted Gmail authorization tokens.");
    folderField.setToolTipText("Gmail folder or label to download (case sensitive). Leave blank for all mail.");
    outDirField.setToolTipText("Required destination folder for the downloaded emails and generated EA-PDF files.");
    unreadOnlyBox.setToolTipText("Download only messages marked unread in Gmail; their read status is not changed.");
    limitSpinner.setToolTipText("Maximum number of messages to download. Set 0 to download all matching messages.");
    ((JSpinner.DefaultEditor) limitSpinner.getEditor()).getTextField().setToolTipText(limitSpinner.getToolTipText());

    addRow(panel, gc, 0, "Email address", userField);
    addPathRow(panel, gc, 1, "Credentials JSON", credentialsField, e -> chooseFile(credentialsField, "Open Gmail Credentials", false));
    addPathRow(panel, gc, 2, "Token directory", tokenDirField, e -> chooseFolder(tokenDirField, "Choose Token Folder", credentialsField));
    addRow(panel, gc, 3, "Sign-in", rememberGmailSignIn);
    addRow(panel, gc, 4, "Folder / label", folderField);
    addPathRow(panel, gc, 5, "Output directory (required)", outDirField,
        e -> chooseFolder(outDirField, "Choose Output Folder", credentialsField, tokenDirField));
    addRow(panel, gc, 6, "Output format", buildProfilePicker(profileBox, false));
    addRow(panel, gc, 7, "Limit (0 = all)", limitSpinner);
    addRow(panel, gc, 8, "Unread filter", unreadOnlyBox);

    JButton runButton = new JButton("Download + Convert Gmail");
    runButton.setToolTipText("Download the selected Gmail messages and create EA-PDF output using these options.");
    runButtons.add(runButton);
    profileBox.setSelectedIndex(0);

    runButton.addActionListener(e -> {
      String credentials = credentialsField.getText().trim();
      if (credentials.isBlank()) {
        showError("Choose a Gmail credentials JSON file.");
        return;
      }
      if (!requireOutputDirectory(outDirField)) return;
      List<String> args = new ArrayList<>();
      String user = userField.getText().trim();
      String tokenDir = tokenDirField.getText().trim();
      putFlag(args, "--user", user, "me");
      putFlag(args, "--credentials", credentials, null);
      putFlag(args, "--token-dir", tokenDir, null);
      putFlag(args, "--folder", folderField.getText().trim(), null);
      putFlag(args, "--out-pdf", outDirField.getText().trim(), null);
      int limit = ((Number) limitSpinner.getValue()).intValue();
      if (limit > 0) {
        args.add("--limit");
        args.add(Integer.toString(limit));
      }
      if (unreadOnlyBox.isSelected()) args.add("--unread-only");

      Choice choice = (Choice) profileBox.getSelectedItem();
      if (choice != null && choice.archiveMode) {
        args.add("--archive-profile");
        args.add(choice.code);
      } else if (choice != null && choice.omitSource) {
        args.add("--omit-source");
      }
      char[] tokenPassword = null;
      if (rememberGmailSignIn.isSelected()) {
        boolean confirmPassword;
        try {
          Path tokenRoot = tokenDir.isBlank() ? GmailTokenStore.defaultRoot() : launchDirectory.resolve(tokenDir);
          confirmPassword = GmailDownloadToPdf.needsTokenPasswordConfirmation(launchDirectory.resolve(credentials),
              tokenRoot, user.isBlank() ? "me" : user);
        } catch (Exception error) {
          showError("Could not check for saved Gmail sign-in. Check the credentials JSON and token directory.");
          return;
        }
        tokenPassword = promptForGmailTokenPassword(confirmPassword);
        if (tokenPassword == null) return;
      }
      try {
        runJavaMain("Gmail", "eapdf.GmailDownloadToPdf", args, configControls.snapshot(), tokenPassword);
      } finally {
        if (tokenPassword != null) Arrays.fill(tokenPassword, '\0');
      }
    });

    addRunRow(panel, gc, 9, runButton);
    addRow(panel, gc, 10, "Optional settings", buildRunConfigPanel(configControls));
    return panel;
  }

  static int showSigningPasswordDialog(Component parent, JPasswordField password) {
    String title = "Signing certificate password";
    JLabel label = new JLabel("Signing certificate password:");
    label.setLabelFor(password);
    password.getAccessibleContext().setAccessibleName("Signing certificate password");
    password.setToolTipText("Enter the password that unlocks your signing certificate; it is not saved in the configuration.");
    label.setLabelFor(password);
    label.setToolTipText(password.getToolTipText());
    JPanel content = new JPanel(new BorderLayout(0, 8));
    content.add(label, BorderLayout.NORTH);
    content.add(password, BorderLayout.CENTER);
    return showPasswordDialog(parent, title, content, password);
  }

  private char[] promptForGmailTokenPassword(boolean confirmPassword) {
    JPasswordField password = new JPasswordField(24);
    JPasswordField confirmation = new JPasswordField(24);
    JPanel content = new JPanel(new java.awt.GridLayout(0, 1, 0, 8));
    String passwordLabel = confirmPassword ? "Choose a password for the new encrypted token store"
        : "Enter the password for the encrypted token store";
    JLabel label = new JLabel(passwordLabel);
    label.setLabelFor(password);
    content.add(label);
    content.add(password);
    if (confirmPassword) {
      JLabel confirmLabel = new JLabel("Confirm password");
      confirmLabel.setLabelFor(confirmation);
      content.add(confirmLabel);
      content.add(confirmation);
    }
    try {
      int choice = showPasswordDialog(frame, "Gmail token password", content, password);
      if (choice != JOptionPane.OK_OPTION) return null;
      char[] entered = password.getPassword();
      char[] repeated = confirmation.getPassword();
      String error = null;
      if (CharBuffer.wrap(entered).chars().allMatch(Character::isWhitespace)) {
        error = "Enter a nonblank Gmail token password.";
      } else if (confirmPassword && !Arrays.equals(entered, repeated)) {
        error = "The Gmail token passwords do not match.";
      }
      Arrays.fill(repeated, '\0');
      if (error == null) return entered;
      Arrays.fill(entered, '\0');
      showError(error);
      return null;
    } finally {
      password.setText("");
      confirmation.setText("");
    }
  }

  private static int showPasswordDialog(Component parent, String title, JPanel content, JPasswordField password) {
    var pane = new JOptionPane(content, JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION) {
      @Override public void selectInitialValue() {
        password.requestFocusInWindow();
      }
    };
    var dialog = pane.createDialog(parent, title);
    addMissingTooltips(dialog.getContentPane(), title);
    int titleWidth = password.getFontMetrics(password.getFont()).stringWidth(title);
    dialog.setMinimumSize(new Dimension(Math.max(440, titleWidth + 160), dialog.getHeight()));
    dialog.setLocationRelativeTo(parent);
    dialog.addWindowFocusListener(new WindowAdapter() {
      @Override public void windowGainedFocus(WindowEvent event) {
        SwingUtilities.invokeLater(password::requestFocusInWindow);
      }
    });
    try {
      dialog.setVisible(true);
      return pane.getValue() instanceof Integer choice ? choice : JOptionPane.CLOSED_OPTION;
    } finally {
      dialog.dispose();
    }
  }

  private boolean requireOutputDirectory(JTextField field) {
    if (!field.getText().isBlank()) return true;
    showError("Choose an output directory before starting conversion.");
    field.requestFocusInWindow();
    return false;
  }

  private void runJavaMain(String label, String mainClass, List<String> args, RunConfigOverrides configOverrides,
                           char[] gmailTokenPassword) {
    if (running) {
      showError("A conversion is already running. Stop it first or wait for it to finish.");
      return;
    }
    Path tempConfigPath;
    Path outputDirectory;
    try {
      String outputFlag = mainClass.equals("eapdf.GmailDownloadToPdf") ? "--out-pdf" : "--out";
      int outputIndex = args.indexOf(outputFlag);
      if (outputIndex < 0 || outputIndex + 1 >= args.size() || args.get(outputIndex + 1).isBlank()) {
        showError("Choose an output directory before starting conversion.");
        return;
      }
      outputDirectory = launchDirectory.resolve(args.get(outputIndex + 1)).normalize();
      if (Files.exists(outputDirectory) && !Files.isDirectory(outputDirectory)) {
        showError("The output path is a file. Choose a folder for the PDFs.");
        return;
      }
      tempConfigPath = writeGuiConfig(configOverrides);
    } catch (Exception ex) {
      showError("Failed to prepare run settings: " + Objects.toString(ex.getMessage(), "unknown error"));
      return;
    }
    final char[] signingPassword;
    if (configOverrides.signing.enabled) {
      JPasswordField password = new JPasswordField(24);
      int choice = showSigningPasswordDialog(frame, password);
      signingPassword = password.getPassword();
      password.setText("");
      if (choice != JOptionPane.OK_OPTION) {
        java.util.Arrays.fill(signingPassword, '\0');
        GuiConversionProcess.deleteTemporaryConfig(tempConfigPath);
        return;
      }
    } else signingPassword = null;
    List<String> command = new ArrayList<>();
    command.add(javaExecutable());
    // The GUI decodes the merged process log as UTF-8, including supervisor output.
    command.add("-Dstdout.encoding=UTF-8");
    command.add("-Dstderr.encoding=UTF-8");
    command.add("-Deapdf.guiConversionFindings=true");
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(mainClass);
    command.addAll(args);

    final Path runLog;
    try {
      runLog=GuiConversionProcess.createRunLog();
    } catch(Exception error) {
      if(signingPassword!=null)java.util.Arrays.fill(signingPassword,'\0');
      GuiConversionProcess.deleteTemporaryConfig(tempConfigPath);
      showError("Could not create the conversion log: "+error.getMessage());return;
    }
    String logNotice=runLog==null?"Recent conversion details are kept in this window.":"Full conversion log: "+runLog;
    List<String> logHeader=List.of("", "== "+label+" ==", "$ "+shellCommand(command),
        "GUI feature overrides: "+describeConfigOverrides(configOverrides),logNotice);
    logArea.setToolTipText(logNotice);
    appendLogLines(logHeader);
    lastOutputDirectory = null;
    final GuiConversionProcess run = new GuiConversionProcess(command,
        Paths.get(System.getProperty("user.dir")), tempConfigPath, signingPassword,
        gmailTokenPassword == null ? null : gmailTokenPassword.clone(), runLog, logHeader);
    conversionProcess = run;
    lastRunError = null;
    findings.clear();
    conversionLimitations = false;
    outputLabel.setText(" ");
    summaryArea.setText("Converting " + label + "..." + System.lineSeparator());
    messageTabs.setSelectedIndex(0);
    setRunning(true, "Running " + label + "...");

    SwingWorker<Integer, Void> worker = new SwingWorker<>() {
      @Override
      protected Integer doInBackground() throws Exception {
        return run.execute(lines -> SwingUtilities.invokeAndWait(() -> appendLogLines(lines)));
      }

      @Override
      protected void done() {
        try {
          int exitCode = get();
          appendLog("Exit code: " + exitCode);
          if(runLog!=null)appendSummary(logNotice);
          RunStatus status = RunStatus.fromExitCode(exitCode, stopRequested(), conversionLimitations);
          if (exitCode == 0 && Files.isDirectory(outputDirectory)) {
            lastOutputDirectory = outputDirectory;
            outputLabel.setText("Saved to: " + outputDirectory);
            outputLabel.setToolTipText(outputDirectory.toString());
          }
          setRunning(false, status.label);
          appendSummary(status.summary);
          if (status == RunStatus.FAILED) {
            findings.failed(Objects.toString(lastRunError, "The conversion process returned exit code " + exitCode + "."));
            showError(status.summary);
          }
        } catch (Exception ex) {
          appendLog("Error: " + ex.getMessage());
          if(runLog!=null)appendSummary(logNotice);
          setRunning(false, stopRequested() ? "Stopped" : "Failed");
          appendSummary(stopRequested() ? RunStatus.STOPPED.summary : RunStatus.FAILED.summary);
          if (!stopRequested()) {
            findings.failed(Objects.toString(ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage(), "Conversion failed."));
            showError(RunStatus.FAILED.summary);
          }
        } finally {
          run.close();
          conversionProcess = null;
          if (closeRequested) {
            frame.dispose();
            System.exit(0);
          }
        }
      }
    };
    worker.execute();
  }

  enum RunStatus {
    FINISHED("Finished", "No conversion findings recorded. Validate the PDFs before accepting them."),
    SOURCE_EXCEPTIONS("Created with limitations",
        "Created with limitations. Review the conversion findings and validate the PDFs before accepting them."),
    STOPPED("Stopped", "Stopped."),
    FAILED("Failed", "The conversion could not finish. Open Conversion Findings for details.");

    final String label;
    final String summary;

    RunStatus(String label, String summary) {
      this.label = label;
      this.summary = summary;
    }

    static RunStatus fromExitCode(int exitCode, boolean stopRequested, boolean conversionLimitations) {
      if (exitCode == 0) return conversionLimitations ? SOURCE_EXCEPTIONS : FINISHED;
      return stopRequested ? STOPPED : FAILED;
    }
  }

  private void stopActiveProcess() {
    if (!running || stopRequested()) return;
    conversionProcess.requestStop();
    progressRefresh.stop();
    appendLog("Stopping active process...");
    statusLabel.setText("Stopping...");
    stopButton.setEnabled(false);
  }

  private void setRunning(boolean running, String status) {
    if (running) {
      runningStatus = status;
      progressStatus.clear();
      progressRefresh.start();
    } else {
      progressRefresh.stop();
      updateProgressCounts();
      progressStatus.clear();
    }
    this.running = running;
    statusLabel.setText(status);
    stopButton.setEnabled(running);
    progressBar.setIndeterminate(running);
    progressBar.setValue(running ? 0 : lastOutputDirectory == null ? 0 : 100);
    if (running) progressBar.setString("0/?");
    openOutputButton.setEnabled(!running && lastOutputDirectory != null);
    findingsButton.setEnabled(!running);
    for (JButton button : runButtons) button.setEnabled(!running);
  }

  private void openOutputFolder() {
    if (lastOutputDirectory == null) return;
    try {
      if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
        throw new java.io.IOException("Folder opening is unavailable on this desktop.");
      }
      Desktop.getDesktop().open(lastOutputDirectory.toFile());
    } catch (Exception ex) {
      showError("Could not open the folder. Your files are in: " + lastOutputDirectory);
    }
  }

  private void appendLog(String line) {appendLogLines(List.of(line));}

  private void appendLogLines(List<String> lines) {
    var detail=new StringBuilder();var summary=new StringBuilder();
    for(String line:lines){
      if (line.startsWith(PdfConversionFindings.GUI_PREFIX)) {
        try {
          findings.read(line);
          conversionLimitations = true;
        } catch (RuntimeException malformed) {
          GuiLog.tail(detail, "A recorded conversion finding could not be read." + System.lineSeparator(), GuiLog.DISPLAY_CHARACTERS);
        }
        continue;
      }
      if (line.startsWith(GuiLog.PROGRESS_PREFIX)) {
        GuiLog.Progress progress = GuiLog.Progress.parse(line);
        if (running && !stopRequested()) progressStatus.accept(progress, System.nanoTime());
        line = GuiLog.PROGRESS_PREFIX + progress.description();
      }
      GuiLog.tail(detail,line+System.lineSeparator(),GuiLog.DISPLAY_CHARACTERS);
      if (line.contains("INCOMPLETE SOURCE:")) conversionLimitations = true;
      String error = conversionError(line),message=null;
      if (line.startsWith("Published PDF: ")) {
        try {
          Path published = Path.of(line.substring("Published PDF: ".length()).trim());
          message = "Converted: " + published.getFileName();
        } catch (java.nio.file.InvalidPathException ex) {message=line;}
      } else if (error != null && (!line.startsWith("Caused by: ") || lastRunError == null)) {
        lastRunError = error;
      } else if (line.startsWith("Skipped email: ")) {
        conversionLimitations = true;
        String[] input = line.substring("Skipped email: ".length()).split(" — ", 2);
        findings.skipped(input[0], input.length == 2 ? input[1] : "");
        message = "Skipped " + input[0] + ". This file could not be included.";
      } else if (line.startsWith("PDF conversion findings: ") || line.startsWith("Skipped email inputs: ")) {
        conversionLimitations = true;
        message = line;
      } else if (line.startsWith("  PDF finding: ")) {
        message = line;
      } else if (line.startsWith("warning: ") || line.startsWith("skipped input: ")
          || line.startsWith("PST non-email items skipped:") || line.startsWith("Unable to write conversion summary:")
          || line.startsWith("[validation] Creation checks skipped")) {
        String technical = line.startsWith("warning: ") ? line.substring("warning: ".length()) : line;
        var warning = ConversionWarningText.operationalWarning(technical);
        if (warning != null) {
          findings.operational(warning, technical);
          conversionLimitations = true;
          message = warning.plain();
        }
      }
      if(message!=null)GuiLog.tail(summary,message+System.lineSeparator(),GuiLog.SUMMARY_CHARACTERS);
    }
    GuiLog.append(logArea,detail.toString(),GuiLog.DISPLAY_CHARACTERS);
    if(!summary.isEmpty())GuiLog.append(summaryArea,summary.toString(),GuiLog.SUMMARY_CHARACTERS);
  }

  private void refreshProgress() {
    if (!running || stopRequested()) return;
    updateProgressCounts();
    statusLabel.setText(progressStatus.text(runningStatus, System.nanoTime()));
  }

  private void updateProgressCounts() {
    GuiLog.Progress progress = progressStatus.latest();
    if (progress == null || progress.completed() == null) return;
    progressBar.setString(progress.completed() + "/" + progress.total());
    long total = progress.total().equals("?") ? 0 : Long.parseLong(progress.total());
    if (total > 0) {
      progressBar.setIndeterminate(false);
      progressBar.setValue((int) Math.min(100, Long.parseLong(progress.completed()) * 100 / total));
    }
  }

  static String conversionError(String line) {
    if (line.regionMatches(true, 0, "error:", 0, 6)) return line.substring(6).trim();
    var failure = JAVA_FAILURE.matcher(line);
    if (!failure.matches()) return null;
    String message = failure.group(2);
    return message == null || message.isBlank() ? "The conversion failed." : message.trim();
  }

  private void appendSummary(String line) {
    GuiLog.append(summaryArea,line+System.lineSeparator(),GuiLog.SUMMARY_CHARACTERS);
  }

  private JPanel inlinePanel(Component... components) {
    JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    for (Component component : components) panel.add(component);
    return panel;
  }

  static RunConfigControls buildRunConfigControls() {
    EapdfConfig cfg = EapdfConfig.normalize(EapdfConfig.get());
    JCheckBox searchIndex = new JCheckBox("Embed searchable index");
    searchIndex.setToolTipText("Embed a compact message-filter index and a separate full-text index for faster offline filtering and searches. Full-text generation uses built-in PDFBox extraction; unsupported outputs retain ordinary search.");
    JCheckBox pdfUa = new JCheckBox("Accessibility (PDF/UA-2)");

    pdfUa.setToolTipText("Add accessibility features targeting PDF/UA-2 (ISO 14289-2:2024). Full conformance requires machine checks and human review.");

    return new RunConfigControls(pdfUa, searchIndex, cfg.signing);
  }

  private Component buildRunConfigPanel(RunConfigControls controls) {
    JButton creator = new JButton("Creator identity...");
    creator.setToolTipText("Identify the person or organization responsible for creating the archive.");
    creator.addActionListener(event -> {
      String value = JOptionPane.showInputDialog(frame,
          "Person or organization responsible for creating these EA-PDF files:", EapdfConfig.get().creator);
      if (value != null) EapdfConfig.get().creator = value.strip();
    });
    JButton certificate = new JButton("Signing settings...");
    certificate.setToolTipText("Choose a signing certificate and optional key alias and signature reason.");
    certificate.addActionListener(event -> {
      JTextField path = new JTextField(controls.signing.pkcs12Path, 36);
      JTextField alias = new JTextField(controls.signing.alias, 24);
      JTextField reason = new JTextField(controls.signing.reason, 24);
      JPanel settings = new JPanel(new GridBagLayout());
      GridBagConstraints gc = new GridBagConstraints();
      gc.insets = new Insets(5, 5, 5, 5);
      addPathRow(settings, gc, 0, "Certificate (.p12 or .pfx)", path, e -> chooseFile(path, "Open Signing Certificate", false));
      addRow(settings, gc, 1, "Key alias (optional)", alias);
      addRow(settings, gc, 2, "Reason (optional)", reason);
      addRow(settings, gc, 3, "", new JLabel("The password is requested when conversion starts."));
      if (JOptionPane.showConfirmDialog(frame, settings, "Digital signature",
          JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
        controls.signing.pkcs12Path = path.getText().trim();
        controls.signing.alias = alias.getText().trim();
        controls.signing.reason = reason.getText().trim();
      }
    });
    JPanel settings = inlinePanel(controls.pdfUa, controls.searchIndex, controls.signOutput, certificate, creator);
    if (!largeText) return settings;

    JScrollPane scroll = new JScrollPane(settings,
        JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    scroll.getHorizontalScrollBar().setUnitIncrement(24);
    Dimension rowSize = settings.getPreferredSize();
    int height = rowSize.height + scroll.getHorizontalScrollBar().getPreferredSize().height;
    scroll.setPreferredSize(new Dimension(rowSize.width, height));
    scroll.setMinimumSize(new Dimension(0, height));
    return scroll;
  }

  static Path writeGuiConfig(RunConfigOverrides overrides) throws Exception {
    return GuiRunConfiguration.write(EapdfConfig.get(), overrides.pdfUaEnabled,
        overrides.searchIndexEnabled, overrides.signing);
  }

  private String describeConfigOverrides(RunConfigOverrides overrides) {
    return "searchIndex=" + overrides.searchIndexEnabled
        + ", pdfUa=" + overrides.pdfUaEnabled
        + ", signing=" + overrides.signing.enabled;
  }

  private void addPathRow(JPanel panel, GridBagConstraints gc, int row, String label, JTextField field,
                          java.awt.event.ActionListener browseAction) {
    JButton browse = new JButton("Browse...");
    browse.setToolTipText("Choose " + label.toLowerCase(java.util.Locale.ROOT) + ".");
    browse.addActionListener(browseAction);
    addPathRow(panel, gc, row, label, field, browse);
  }

  private void addPathRow(JPanel panel, GridBagConstraints gc, int row, String label, JTextField field, Component actions) {
    JPanel pathPanel = new JPanel(new BorderLayout(8, 0));
    pathPanel.add(field, BorderLayout.CENTER);
    pathPanel.add(actions, BorderLayout.EAST);
    addRow(panel, gc, row, label, pathPanel);
  }

  private void addRunRow(JPanel panel, GridBagConstraints gc, int row, JButton button) {
    gc.gridy = row;
    gc.gridx = 0;
    gc.gridwidth = 2;
    gc.weightx = 1.0;
    gc.fill = GridBagConstraints.NONE;
    gc.anchor = GridBagConstraints.WEST;
    panel.add(button, gc);
  }

  private void addNoteRow(JPanel panel, GridBagConstraints gc, int row, String note) {
    JLabel label = new JLabel("<html><span style='color:#555555;'>" + note + "</span></html>");
    GridBagConstraints noteGc = (GridBagConstraints) gc.clone();
    noteGc.gridy = row;
    noteGc.gridx = 1;
    noteGc.weightx = 1.0;
    noteGc.fill = GridBagConstraints.HORIZONTAL;
    noteGc.anchor = GridBagConstraints.NORTHWEST;
    noteGc.insets = new Insets(0, 6, 6, 6);
    panel.add(label, noteGc);
  }

  private void addRow(JPanel panel, GridBagConstraints gc, int row, String label, Component component) {
    addMissingTooltips(component, label);
    GridBagConstraints left = (GridBagConstraints) gc.clone();
    left.gridy = row;
    left.gridx = 0;
    left.weightx = 0;
    left.fill = GridBagConstraints.NONE;
    left.anchor = GridBagConstraints.NORTHWEST;
    JLabel fieldLabel = new JLabel(label);
    fieldLabel.setLabelFor(component);
    fieldLabel.setToolTipText(tooltipFor(component, label));
    panel.add(fieldLabel, left);

    GridBagConstraints right = (GridBagConstraints) gc.clone();
    right.gridy = row;
    right.gridx = 1;
    right.weightx = 1.0;
    right.fill = GridBagConstraints.HORIZONTAL;
    right.anchor = GridBagConstraints.NORTHWEST;
    panel.add(component, right);
  }

  static String tooltipFor(Component component, String fallback) {
    if (component instanceof javax.swing.JComponent field && field.getToolTipText() != null)
      return field.getToolTipText();
    if (component instanceof java.awt.Container container)
      for (Component child : container.getComponents()) {
        String help = tooltipFor(child, null);
        if (help != null) return help;
      }
    return fallback;
  }

  static void addMissingTooltips(Component component, String context) {
    if (component instanceof javax.swing.JComponent field && field.getToolTipText() == null) {
      if (field instanceof javax.swing.AbstractButton button)
        field.setToolTipText(button.getText() == null || button.getText().isBlank() ? context : button.getText());
      else if ((field instanceof javax.swing.text.JTextComponent text && text.isEditable()) || field instanceof JComboBox<?> || field instanceof JSpinner)
        field.setToolTipText(context);
    }
    if (component instanceof java.awt.Container container)
      for (Component child : container.getComponents()) addMissingTooltips(child, context);
  }

  private GridBagConstraints defaultConstraints() {
    GridBagConstraints gc = new GridBagConstraints();
    gc.insets = new Insets(6, 6, 6, 6);
    gc.anchor = GridBagConstraints.NORTHWEST;
    return gc;
  }

  private void chooseFile(JTextField field, String title, boolean emailFiles) {
    var owner = SwingUtilities.getWindowAncestor(field);
    Path start = chooseStartPath(field);
    Path current = fieldPath(field);
    boolean hasFilename = current != null && start.equals(current.getParent());
    if (useKdeDialog) {
      String filter = emailFiles ? "*.eml *.EML *.msg *.MSG *.pst *.PST *.mbox *.MBOX|Email files\n*|All files" : null;
      try {
        Path selected = KdeSwingDialog.choose(owner == null ? frame : owner, title, hasFilename ? current : start,
            KdeFileDialog.Mode.OPEN, filter);
        if (selected != null) field.setText(selected.toString());
      } catch (IOException error) {
        showError(error.getMessage());
      }
      return;
    }
    var dialog = owner instanceof Dialog parent ? new FileDialog(parent, title, FileDialog.LOAD)
        : new FileDialog(frame, title, FileDialog.LOAD);
    try {
      dialog.setDirectory(start.toString());
      if (hasFilename) dialog.setFile(current.getFileName().toString());
      if (emailFiles) dialog.setFilenameFilter((directory, name) ->
          EmailToPDFA.inputKind(new File(directory, name).toPath()) != EmailToPDFA.InputKind.UNSUPPORTED);
      showFileDialog.accept(dialog);
      String filename = dialog.getFile();
      if (filename != null && !filename.isEmpty()) {
        field.setText(new File(dialog.getDirectory(), filename).toPath().toAbsolutePath().normalize().toString());
      }
    } finally {
      dialog.dispose();
    }
  }

  private void chooseFolder(JTextField field, String title, JTextField... anchorFields) {
    if (pendingFolder != null) return;
    Path start = chooseStartPath(field, anchorFields);
    if (!NativeFolderDialog.requiresWorker()) {
      try { applyFolderSelection(field, folderPicker.choose(frame, title, start)); }
      catch (IOException error) { showError(error.getMessage()); }
      catch (InterruptedException error) { Thread.currentThread().interrupt(); }
      return;
    }
    frame.setEnabled(false);
    pendingFolder = new SwingWorker<>() {
      @Override protected Path doInBackground() throws IOException, InterruptedException {
        return folderPicker.choose(frame, title, start);
      }

      @Override protected void done() {
        pendingFolder = null;
        frame.setEnabled(true);
        frame.toFront();
        try { applyFolderSelection(field, get()); }
        catch (CancellationException ignored) { }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        catch (ExecutionException error) { showError(error.getCause().getMessage()); }
      }
    };
    pendingFolder.execute();
  }

  private static void applyFolderSelection(JTextField field, Path selected) {
    if (selected != null) field.setText(selected.toAbsolutePath().normalize().toString());
  }

  private Path chooseStartPath(JTextField field, JTextField... anchorFields) {
    Path current = pathFromField(field);
    if (current != null) return current;
    if (anchorFields != null) {
      for (JTextField anchor : anchorFields) {
        Path anchorPath = pathFromField(anchor);
        if (anchorPath != null) return anchorPath;
      }
    }
    return launchDirectory;
  }

  private Path pathFromField(JTextField field) {
    Path path = fieldPath(field);
    if (path == null) return null;
    if (Files.isDirectory(path)) return path;
    Path parent = path.getParent();
    if (parent != null && Files.isDirectory(parent)) return parent;
    return null;
  }

  private static Path fieldPath(JTextField field) {
    if (field == null || field.getText().isBlank()) return null;
    try { return Path.of(field.getText().strip()).toAbsolutePath().normalize(); }
    catch (InvalidPathException ignored) { return null; }
  }

  private void putFlag(List<String> args, String flag, String value, String defaultValue) {
    String normalized = value == null ? "" : value.trim();
    if (normalized.isBlank()) return;
    if (normalized.equals(defaultValue)) return;
    args.add(flag);
    args.add(normalized);
  }

  private void showError(String message) {
    JOptionPane.showMessageDialog(frame, message, "EA-PDF GUI", JOptionPane.ERROR_MESSAGE);
  }

  private String javaExecutable() {
    Path javaBin = Paths.get(System.getProperty("java.home"), "bin",
        System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java");
    return Files.exists(javaBin) ? javaBin.toString() : "java";
  }

  static String shellCommand(List<String> command) {
    List<String> quoted = new ArrayList<>();
    for (String part : command) {
      if (part == null) continue;
      if (part.isBlank() || part.matches(".*\\s+.*")) quoted.add("\"" + part.replace("\"", "\\\"") + "\"");
      else quoted.add(part);
    }
    return String.join(" ", quoted);
  }

  private static final class Choice {
    final String label;
    final String code;
    final boolean archiveMode;
    final boolean omitSource;

    Choice(String label, String code, boolean archiveMode, boolean omitSource) {
      this.label = label;
      this.code = code;
      this.archiveMode = archiveMode;
      this.omitSource = omitSource;
    }

    @Override
    public String toString() {
      return label;
    }
  }

  static final class RunConfigControls {
    final JCheckBox pdfUa;
    final JCheckBox searchIndex;
    final JCheckBox signOutput;
    final EapdfConfig.SigningConfig signing;

    RunConfigControls(JCheckBox pdfUa, JCheckBox searchIndex, EapdfConfig.SigningConfig defaults) {
      this.pdfUa = pdfUa;
      this.searchIndex = searchIndex;
      this.signing = new Gson().fromJson(new Gson().toJson(defaults), EapdfConfig.SigningConfig.class);
      this.signOutput = new JCheckBox("Sign output");
      this.signOutput.setToolTipText("Sign each outer EA-PDF with your certificate. Embedded files stay unchanged.");
    }

    RunConfigOverrides snapshot() {
      EapdfConfig.SigningConfig copy = new Gson().fromJson(new Gson().toJson(signing), EapdfConfig.SigningConfig.class);
      copy.enabled = signOutput.isSelected();
      return new RunConfigOverrides(
          pdfUa.isSelected(), searchIndex.isSelected(), copy);
    }
  }

  static final class RunConfigOverrides {
    final boolean pdfUaEnabled;
    final boolean searchIndexEnabled;
    final EapdfConfig.SigningConfig signing;

    RunConfigOverrides(boolean pdfUaEnabled, boolean searchIndexEnabled,
        EapdfConfig.SigningConfig signing) {
      this.pdfUaEnabled = pdfUaEnabled;
      this.searchIndexEnabled = searchIndexEnabled;
      this.signing = signing;
    }
  }
}
