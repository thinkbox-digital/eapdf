package eapdf.dialog;

import java.awt.Toolkit;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import javax.swing.SwingWorker;

/** Runs the KDE picker off the Swing event thread while its owner waits for the selection. */
public final class KdeSwingDialog {
  private KdeSwingDialog() { }

  public static Path choose(Window owner, String title, Path initial, KdeFileDialog.Mode mode, String filter) throws IOException {
    var loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
    var worker = new SwingWorker<Path, Void>() {
      @Override protected Path doInBackground() throws IOException, InterruptedException {
        return KdeFileDialog.choose(title, initial, mode, filter);
      }

      @Override protected void done() { loop.exit(); }
    };
    boolean ownerEnabled = owner.isEnabled();
    owner.setEnabled(false);
    try {
      worker.execute();
      if (!loop.enter()) {
        worker.cancel(true);
        throw new IOException("Could not wait for the KDE file picker.");
      }
      return worker.get();
    } catch (InterruptedException error) {
      worker.cancel(true);
      Thread.currentThread().interrupt();
      throw new IOException("The KDE file picker was interrupted.", error);
    } catch (ExecutionException error) {
      if (error.getCause() instanceof IOException failure) throw failure;
      throw new IOException("The KDE file picker could not complete the selection.", error.getCause());
    } finally {
      owner.setEnabled(ownerEnabled);
      if (ownerEnabled && owner.isShowing()) owner.toFront();
    }
  }
}
