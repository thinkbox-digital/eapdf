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
    static Object field(Object owner,String name) throws Exception {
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
    static void capture(Component surface, Path output) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            BufferedImage image=new BufferedImage(surface.getWidth(),surface.getHeight(),BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics=image.createGraphics();
            if (surface instanceof JRootPane) {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            }
            try {surface.printAll(graphics);}finally{graphics.dispose();}
            try {ImageIO.write(image,"png",output.toFile());}catch(Exception error){throw new RuntimeException(error);}
        });
    }
    public static void main(String[] args) throws Exception {
        boolean collection = args.length == 4 && args[3].equals("--collection");
        if(args.length!=3&&args.length!=5&&!collection)throw new IllegalArgumentException("Usage: CaptureScreenshots creator|validator WORK OUTPUT [--collection | WIDTH HEIGHT]");
        String mode=args[0];if(!mode.equals("creator")&&!mode.equals("validator"))throw new IllegalArgumentException("Unknown capture mode: "+mode);
        Path work=Path.of(args[1]);Path output=Path.of(args[2]);Files.createDirectories(output);
        int width=args.length==5?Integer.parseInt(args[3]):1200;
        int height=args.length==5?Integer.parseInt(args[4]):mode.equals("creator")?955:850;
        if(width<1||height<1)throw new IllegalArgumentException("Capture dimensions must be positive");
        Path validationInput = mode.equals("validator") && collection
                ? createdCollection(work) : work.resolve("manual_1m.pdf");
        Object[] instance={null};
        SwingUtilities.invokeAndWait(()->{
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                if(mode.equals("creator")) {
                    var gui=new EapdfGui();instance[0]=gui;invoke(gui,"show");
                    JFrame frame=(JFrame)field(gui,"frame");
                    if (!collection) {frame.setSize(width,height);frame.validate();}
                    var fields=components(frame,JTextField.class);fields.get(0).setText(work.resolve("emails").toString());fields.get(1).setText(work.resolve("converted").toString());
                    components(frame,JComboBox.class).getFirst().setSelectedIndex(collection ? 4 : 2);
                } else {
                    var gui=new ValidatorGui(new JavaValidatorEngine());instance[0]=gui;gui.show();
                    if (!collection) ((JFrame)field(gui,"frame")).setSize(width,height);
                    ((JTextField)field(gui,"file")).setText(validationInput.toString());
                }
            } catch(Exception error){throw new RuntimeException(error);}
        });
        Object gui=instance[0];JFrame frame=(JFrame)field(gui,"frame");
        if (!collection) capture(frame,output.resolve(mode+"-ready.png"));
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
        capture(collection ? frame.getRootPane() : frame,output.resolve(mode+"-complete.png"));
        if(mode.equals("creator") && !collection) {
            SwingUtilities.invokeAndWait(()->{
                var tabs=components(frame,JTabbedPane.class).getFirst();tabs.setSelectedIndex(1);frame.validate();
            });
            capture(frame,output.resolve("creator-gmail.png"));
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
