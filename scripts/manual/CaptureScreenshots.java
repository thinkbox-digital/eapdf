package eapdf;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Documentation-only capture of the real Swing applications using fictional mail. */
public final class CaptureScreenshots {
    static Object field(Object owner,String name) throws ReflectiveOperationException {
        Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);
    }
    static void invoke(Object owner,String name) throws Exception {
        Method method=owner.getClass().getDeclaredMethod(name);method.setAccessible(true);method.invoke(owner);
    }
    static <T> java.util.List<T> components(Container root,Class<T> type) {
        var result=new ArrayList<T>();
        for(Component component:root.getComponents()) {
            if(type.isInstance(component))result.add(type.cast(component));
            if(component instanceof Container container)result.addAll(components(container,type));
        }
        return result;
    }
    static void capture(JFrame frame, Path output, int scale, boolean collection) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Component surface = collection || scale > 1 ? frame.getRootPane() : frame;
            var image = new BufferedImage(surface.getWidth() * scale, surface.getHeight() * scale, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.scale(scale, scale);
                if (collection || scale > 1) {
                    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                }
                surface.printAll(graphics);
                ImageIO.write(image, "png", output.toFile());
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            } finally {
                graphics.dispose();
            }
        });
    }
    static void showValidatorDetails(Object gui, JFrame frame, long deadline) throws Exception {
        var table = (JTable) field(gui, "table");
        var specification = (JTextPane) field(gui, "specification");
        SwingUtilities.invokeAndWait(() -> {
            for (int row = 0; row < table.getRowCount(); row++) {
                if (!"MESSAGE_SOURCE_COVERAGE".equals(table.getValueAt(row, 2))) continue;
                table.setRowSelectionInterval(row, row);
                table.scrollRectToVisible(table.getCellRect(row, 0, true));
                return;
            }
            throw new IllegalStateException("The sample PDF is missing the source coverage finding");
        });
        while (true) {
            boolean[] rendering = {true};
            SwingUtilities.invokeAndWait(() -> {
                try {
                    rendering[0] = field(specification, "rendering") != null;
                    if (!rendering[0]) {
                        specification.setCaretPosition(0);
                        frame.validate();
                    }
                } catch (ReflectiveOperationException error) {
                    throw new IllegalStateException(error);
                }
            });
            if (!rendering[0]) return;
            if (System.nanoTime() > deadline) throw new IllegalStateException("Specification page did not finish rendering");
            Thread.sleep(200);
        }
    }
    public static void main(String[] args) throws Exception {
        boolean collection = args.length == 4 && args[3].equals("--collection");
        if(args.length!=3&&!collection&&args.length!=5&&args.length!=6)throw new IllegalArgumentException("Usage: CaptureScreenshots creator|validator WORK OUTPUT [--collection | WIDTH HEIGHT [SCALE]]");
        String mode=args[0];if(!mode.equals("creator")&&!mode.equals("validator"))throw new IllegalArgumentException("Unknown capture mode: "+mode);
        Path work=Path.of(args[1]);Path output=Path.of(args[2]);Files.createDirectories(output);
        int width=args.length>=5?Integer.parseInt(args[3]):1200;
        int height=args.length>=5?Integer.parseInt(args[4]):mode.equals("creator")?955:850;
        int scale=args.length==6?Integer.parseInt(args[5]):1;
        if(width<1||height<1||scale<1)throw new IllegalArgumentException("Capture dimensions and scale must be positive");
        Path validationInput = mode.equals("validator") && collection
                ? createdCollection(work) : work.resolve("manual_1m.pdf");
        Object[] instance={null};
        SwingUtilities.invokeAndWait(()->{
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                if(mode.equals("creator")) {
                    var gui=new EapdfGui();instance[0]=gui;invoke(gui,"show");
                    JFrame frame=(JFrame)field(gui,"frame");
                    if (!collection) { frame.setSize(width,height);frame.validate(); }
                    var fields=components(frame,JTextField.class);fields.get(0).setText(work.resolve("emails").toString());fields.get(1).setText(work.resolve("converted").toString());
                    components(frame,JComboBox.class).getFirst().setSelectedIndex(collection ? 4 : 2);
                } else {
                    var gui=new ValidatorGui(new JavaValidatorEngine());instance[0]=gui;gui.show();
                    JFrame frame = (JFrame) field(gui, "frame");
                    if (!collection) frame.setSize(width, height);
                    if (scale > 1) {
                        Rectangle screen = frame.getGraphicsConfiguration().getBounds();
                        frame.setLocation(screen.x + (screen.width - width) / 2, screen.y);
                        frame.validate();
                        var split = components(frame, JSplitPane.class).getFirst();
                        split.setDividerLocation(0.34);
                        frame.validate();
                    }
                    ((JTextField)field(gui,"file")).setText(validationInput.toString());
                }
            } catch(Exception error){throw new RuntimeException(error);}
        });
        Object gui=instance[0];JFrame frame=(JFrame)field(gui,"frame");
        if (!collection) capture(frame,output.resolve(mode+"-ready.png"),scale,false);
        SwingUtilities.invokeAndWait(()->{
            try {
                if(mode.equals("creator")) components(frame,JButton.class).stream().filter(b->b.getText().equals("Convert Local Input")).findFirst().orElseThrow().doClick();
                else invoke(gui,"start");
            }catch(Exception error){throw new RuntimeException(error);}
        });
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(180);
        while(true){
            boolean[] running={true};SwingUtilities.invokeAndWait(()->{try{running[0]=(boolean)field(gui,"running");}catch(Exception error){throw new RuntimeException(error);}});
            if(!running[0])break;if(System.nanoTime()>deadline)throw new IllegalStateException("Application did not finish");Thread.sleep(200);
        }
        if (collection && mode.equals("creator")) System.out.println("Created " + createdCollection(work));
        if (mode.equals("validator") && scale > 1) showValidatorDetails(gui, frame, deadline);
        capture(frame,output.resolve(mode+"-complete.png"),scale,collection);
        if(mode.equals("creator") && !collection) {
            SwingUtilities.invokeAndWait(()->{
                var tabs=components(frame,JTabbedPane.class).getFirst();tabs.setSelectedIndex(1);frame.validate();
            });
            capture(frame,output.resolve("creator-gmail.png"),scale,false);
        }
        SwingUtilities.invokeAndWait(()->{
            try {if(!mode.equals("creator"))invoke(gui,"clear");}
            catch(Exception error){throw new RuntimeException(error);}
            frame.dispose();
        });System.exit(0);
    }

    private static Path createdCollection(Path work) throws java.io.IOException {
        try (var files = Files.list(work.resolve("converted"))) {
            var collections = files.filter(path -> path.getFileName().toString().endsWith("_1c.pdf")).toList();
            if (collections.size() != 1) throw new IllegalStateException("Expected one 1c PDF from the Creator");
            return collections.getFirst().normalize();
        }
    }
}
