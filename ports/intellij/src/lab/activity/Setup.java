package lab.activity;

import com.intellij.ide.util.PropertiesComponent;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.event.*;

/** Native project-window setup. Closing a picker cancels the remaining setup. */
final class Setup {
    record Result(SessionRun.Settings settings, Path folder, boolean home, boolean remember) {}
    private record Selection(String name, List<Catalog.Profile> profiles, boolean shuffle, boolean remember) {}
    private record Destination(String label, Path path, boolean home) {
        public String toString() { return label+"   ·   "+path; }
    }
    private final Component owner;
    private final List<Catalog.Profile> last;
    private static final String PRESETS = "org.albatany.activitylab.languagePresets";
    Setup(Component owner, List<Catalog.Profile> last) { this.owner = owner; this.last = last; }

    Result run(List<Path> roots) throws IOException {
        Selection selection = selectLanguages();
        if (selection == null) return null;
        String output = choose("Output behavior", "What should happen to each sample?", List.of("Automatic Deleted","Typed"));
        if (output == null) return null;
        boolean automatic = output.equals("Automatic Deleted"), animated = false;
        int add = 0, remove = 0;
        if (!automatic) {
            String ratio = choose("Edit pattern","Lines to add and remove on each visit",List.of("Balanced (1:1)","Steady growth (4:1)","Fast growth (8:1)"));
            if (ratio == null) return null;
            add = ratio.startsWith("Fast") ? 8 : 4;
            remove = ratio.startsWith("Balanced") ? 4 : 1;
            String style = choose("Typing style","How should new code appear?",List.of("Instant","Animated Writing"));
            if (style == null) return null;
            animated = style.equals("Animated Writing");
        }
        String duration = choose("Session duration","Choose a time limit",List.of("5 minutes","15 minutes","30 minutes","1 hour","2 hours","4 hours","6 hours","8 hours","Custom duration","Until stopped"));
        if (duration == null) return null;
        int minutes = 0;
        if (duration.equals("Custom duration")) {
            while (true) {
                String value = JOptionPane.showInputDialog(owner,"Enter a whole number from 1 to 480.","Custom duration",JOptionPane.QUESTION_MESSAGE);
                if (value == null) return null;
                try { minutes = Integer.parseInt(value.trim()); } catch (NumberFormatException e) { minutes = 0; }
                if (minutes >= 1 && minutes <= 480) break;
            }
        } else if (!duration.equals("Until stopped")) {
            minutes = Integer.parseInt(duration.split(" ")[0]) * (duration.contains("hour") ? 60 : 1);
        }
        Integer seconds = choose("Edit interval","Seconds between editing steps",List.of(15,30,60,120));
        if (seconds == null) return null;
        var destinations = new ArrayList<Destination>();
        for (Path root : roots) destinations.add(new Destination("Current Project",root,false));
        destinations.add(new Destination(".vscode-activity-lab",Path.of(System.getProperty("user.home"),".vscode-activity-lab"),true));
        Destination target = choose("Start session in…","Select a folder to start writing",destinations);
        if (target == null) return null;
        return new Result(new SessionRun.Settings(selection.profiles,selection.name,selection.shuffle,automatic,add,remove,animated,minutes,seconds),
                target.path,target.home,selection.remember);
    }

    private Selection selectLanguages() throws IOException {
        var choices = new ArrayList<>(List.of("Pick Languages","Saved Presets","Professional Modes"));
        if (!last.isEmpty()) choices.add(0,"Use Last Selection");
        String source = choose("Activity Lab","Choose your languages",choices);
        if (source == null) return null;
        if (source.equals("Use Last Selection")) return manual(last);
        if (source.equals("Professional Modes")) {
            var roles = list("Professional Modes",Catalog.modes(),false,List.of(),
                m -> m.title()+"   ·   "+m.category(), m -> m.summary()+"   "+labels(m.profiles()), m -> glyph(m.icon()));
            if (roles.isEmpty()) return null;
            var mode = roles.get(0);
            return new Selection(mode.title(),mode.profiles(),false,false);
        }
        if (source.equals("Saved Presets")) {
            Properties presets = readPresets();
            var names = presets.stringPropertyNames().stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
            if (names.isEmpty()) { message("Save a selection from Pick Languages to create your first preset."); return null; }
            String name = choose("Saved Presets","Choose a named selection",names);
            if (name == null) return null;
            String action = choose("Saved Presets",name,List.of("Use Preset","Delete Preset"));
            if ("Delete Preset".equals(action)) {
                if (JOptionPane.showConfirmDialog(owner,"Delete “"+name+"”?","Delete Preset",JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                    propsUpdate(name,null);
                }
                return null;
            }
            if (action == null) return null;
            var members = new ArrayList<Catalog.Profile>();
            for (String label : presets.getProperty(name).split("\n")) {
                var profile = Catalog.profiles().stream().filter(p -> p.label().equals(label)).findFirst();
                if (profile.isEmpty()) { message("A language in this preset is unavailable."); return null; }
                members.add(profile.get());
            }
            return new Selection(name,List.copyOf(members),members.size()>1,false);
        }
        var selected = list("Pick Languages",Catalog.profiles(),true,last,Catalog.Profile::label,
                p -> p.category()+"   "+p.ext(), p -> "");
        if (selected.isEmpty()) return null;
        String action = choose("Language selection","Choose how to keep these languages",List.of("Use Once","Save Preset"));
        if (action == null) return null;
        if (action.equals("Save Preset")) {
            while (true) {
                String name = JOptionPane.showInputDialog(owner,"Name this language selection","Save Preset",JOptionPane.QUESTION_MESSAGE);
                if (name == null) return null;
                String cleaned = name.trim();
                if (cleaned.isEmpty() || readPresets().stringPropertyNames().stream().anyMatch(cleaned::equalsIgnoreCase)) {
                    message("Enter a new, nonempty preset name."); continue;
                }
                propsUpdate(cleaned,String.join("\n",selected.stream().map(Catalog.Profile::label).toList()));
                break;
            }
        }
        return manual(selected);
    }
    private static Selection manual(List<Catalog.Profile> selected) {
        return new Selection(selected.size()==1 ? "Single language" : "Multiple languages",List.copyOf(selected),selected.size()>1,true);
    }
    private static String labels(List<Catalog.Profile> values) { return String.join(", ",values.stream().map(Catalog.Profile::label).toList()); }
    private static Properties readPresets() throws IOException {
        var result = new Properties();
        String raw = PropertiesComponent.getInstance().getValue(PRESETS);
        if (raw != null) result.load(new StringReader(raw));
        return result;
    }
    private static void propsUpdate(String name,String value) throws IOException {
        var presets = readPresets();
        if (value == null) presets.remove(name); else presets.setProperty(name,value);
        var writer = new StringWriter();
        presets.store(writer,null);
        PropertiesComponent.getInstance().setValue(PRESETS,writer.toString());
    }
    private void message(String text) { JOptionPane.showMessageDialog(owner,text,"Activity Lab",JOptionPane.INFORMATION_MESSAGE); }
    private <T> T choose(String title,String text,List<T> options) {
        Object result = JOptionPane.showInputDialog(owner,text,title,JOptionPane.PLAIN_MESSAGE,null,options.toArray(),options.get(0));
        return options.stream().filter(item -> item.equals(result)).findFirst().orElse(null);
    }
    private static String glyph(String icon) {
        return switch (icon) {
            case "layers","table","layout","browser","device-desktop" -> "▤";
            case "bug","shield","lock","workspace-trusted" -> "◇";
            case "database","server","server-process","package" -> "▦";
            case "graph","graph-line","graph-scatter","pulse" -> "∿";
            case "device-mobile","circuit-board","settings-gear" -> "⚙";
            case "symbol-function","terminal","symbol-operator" -> "ƒ";
            case "search","inspect","eye" -> "⌕";
            case "play","unmute" -> "▷";
            case "globe","cloud","radio-tower" -> "◎";
            default -> "◈";
        };
    }
    private <T> List<T> list(String title,List<T> data,boolean multi,List<T> initial,Function<T,String> name,
                             Function<T,String> detail,Function<T,String> icon) {
        var checked = new LinkedHashSet<>(initial);
        var model = new DefaultListModel<T>(); var rows = new JList<T>(model);
        var search = new JTextField(); var note = new JLabel();
        rows.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        rows.setCellRenderer((list,item,index,selected,focus) -> {
            var row = new DefaultListCellRenderer();
            String symbol = multi ? (checked.contains(item) ? "☑" : "☐") : icon.apply(item);
            row.getListCellRendererComponent(list,symbol+"   "+name.apply(item),index,selected,focus);
            row.setToolTipText(detail.apply(item)); return row;
        });
        Runnable refresh = () -> {
            T previous = rows.getSelectedValue();
            String query = search.getText().strip().toLowerCase(Locale.ROOT); model.clear();
            for (T item : data) if ((name.apply(item)+" "+detail.apply(item)).toLowerCase(Locale.ROOT).contains(query)) model.addElement(item);
            if (previous != null) rows.setSelectedValue(previous,true);
            if (!model.isEmpty() && rows.getSelectedIndex()<0) rows.setSelectedIndex(0);
            if (multi) note.setText(checked.size()+" selected · Click or press Space to toggle");
        };
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e){refresh.run();} public void removeUpdate(DocumentEvent e){refresh.run();}
            public void changedUpdate(DocumentEvent e){refresh.run();}
        });
        Runnable toggle = () -> { T value=rows.getSelectedValue(); if (value!=null) {
            if (!checked.remove(value)) checked.add(value);
            note.setText(checked.size()+" selected · Click or press Space to toggle"); rows.repaint();
        }};
        if (multi) {
            rows.addMouseListener(new MouseAdapter(){ public void mouseClicked(MouseEvent e){
                int i=rows.locationToIndex(e.getPoint());
                if (i>=0 && rows.getCellBounds(i,i).contains(e.getPoint())) toggle.run();
            }});
            rows.getInputMap().put(KeyStroke.getKeyStroke("SPACE"),"toggle");
            rows.getActionMap().put("toggle",new AbstractAction(){public void actionPerformed(ActionEvent e){toggle.run();}});
        } else rows.addListSelectionListener(e -> {
            T v=rows.getSelectedValue();
            note.setText(v == null ? "" : "<html><body style='width:370px'>"+escape(detail.apply(v))+"</body></html>");
        });
        var filter = new JPanel(new BorderLayout(8,0)); var caption = new JLabel("Search");
        caption.setLabelFor(search); filter.add(caption,BorderLayout.WEST); filter.add(search);
        var pane = new JPanel(new BorderLayout(0,9)); pane.add(filter,BorderLayout.NORTH); pane.add(new JScrollPane(rows));
        pane.add(note,BorderLayout.SOUTH); pane.setPreferredSize(new Dimension(525,325)); refresh.run();
        if (JOptionPane.showConfirmDialog(owner,pane,title,JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return List.of();
        if (multi) return data.stream().filter(checked::contains).toList();
        return rows.getSelectedValue()==null ? List.of() : List.of(rows.getSelectedValue());
    }
    static String escape(String text) {
        return text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
    }
}
