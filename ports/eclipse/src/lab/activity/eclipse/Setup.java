package lab.activity.eclipse;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Function;

import lab.activity.Catalog;
import lab.activity.SessionRun;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.preferences.UserScope;
import org.eclipse.jface.dialogs.*;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.*;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.osgi.service.prefs.BackingStoreException;

final class Setup {
    record Result(SessionRun.Settings settings, boolean home, boolean remember) {}
    private record Selection(String name,List<Catalog.Profile> members,boolean shuffle,boolean remember) {}
    private final Shell shell;
    private final List<Catalog.Profile> last;
    Setup(Shell shell,List<Catalog.Profile> last) { this.shell = shell; this.last = last; }

    Result choose() throws IOException, BackingStoreException {
        var source = new ArrayList<>(List.of("Pick Languages","Saved Presets","Professional Modes"));
        if (!last.isEmpty()) source.add(0,"Use Last Selection");
        String choice = pick("Activity Lab","Choose languages for this session",source);
        if (choice == null) return null;
        Selection group = switch (choice) {
            case "Professional Modes" -> {
                var role = pick("Professional Modes","Search by role or language",Catalog.modes(),
                        m -> m.title() + "  ·  " + m.category() + "  ·  " + String.join(", ", m.profiles().stream().map(Catalog.Profile::label).toList()));
                yield role == null ? null : new Selection(role.title(),role.profiles(),false,false);
            }
            case "Saved Presets" -> saved();
            case "Use Last Selection" -> manual(last);
            default -> languages();
        };
        if (group == null) return null;
        String behavior = pick("Output behavior","Choose what happens on each visit",List.of("Automatic Deleted","Typed"));
        if (behavior == null) return null;
        boolean auto = behavior.equals("Automatic Deleted"), animated = false;
        int add = 0, remove = 0;
        if (!auto) {
            String ratio = pick("Edit pattern","Choose an addition and removal ratio",List.of("Balanced (1:1)","Steady growth (4:1)","Fast growth (8:1)"));
            if (ratio == null) return null;
            add = ratio.startsWith("Fast") ? 8 : 4;
            remove = ratio.startsWith("Balanced") ? 4 : 1;
            String style = pick("Typing style","Choose how text appears",List.of("Instant","Animated Writing"));
            if (style == null) return null;
            animated = style.equals("Animated Writing");
        }
        String duration = pick("Session duration","Choose the time limit in minutes",List.of("5","15","30","60","120","240","360","480","Custom duration","Until stopped"));
        if (duration == null) return null;
        int minutes = 0;
        if (duration.equals("Custom duration")) {
            var input = new InputDialog(shell,"Custom duration","Minutes (1–480)","15",v -> {
                try { int n = Integer.parseInt(v.trim()); if(n >= 1 && n <= 480) return null; }
                catch (NumberFormatException ignored) {}
                return "Enter a whole number from 1 to 480.";
            });
            if (input.open() != Window.OK) return null;
            minutes = Integer.parseInt(input.getValue().trim());
        } else if (!duration.equals("Until stopped")) minutes = Integer.parseInt(duration);
        Integer seconds = pick("Edit interval","Seconds between visits",List.of(15,30,60,120));
        if (seconds == null) return null;
        var workspace = "Current Workspace  ·  " + ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString();
        var home = ".vscode-activity-lab  ·  " + Path.of(System.getProperty("user.home"),".vscode-activity-lab");
        String destination = pick("Start session in…","Choose where to create the new session folder",List.of(workspace,home));
        if (destination == null) return null;
        return new Result(new SessionRun.Settings(group.members(),group.name(),group.shuffle(),auto,add,remove,animated,minutes,seconds),
                home.equals(destination),group.remember());
    }
    private <T> T pick(String title,String question,List<T> values) {
        return pick(title, question, values, Object::toString);
    }
    private <T> T pick(String title,String question,List<T> values,Function<T,String> display) {
        Map<Object,String> text = new HashMap<>();
        values.forEach(value -> text.put(value,display.apply(value)));
        var dialog = new ElementListSelectionDialog(shell,new LabelProvider() {
            @Override public String getText(Object obj) { return text.get(obj); }
        });
        dialog.setTitle(title); dialog.setMessage(question);
        dialog.setElements(values.toArray()); dialog.setInitialSelections(new Object[]{values.get(0)});
        if (dialog.open() != Window.OK) return null;
        Object result = dialog.getFirstResult();
        return values.stream().filter(v -> v.equals(result)).findFirst().orElse(null);
    }
    private static Selection manual(List<Catalog.Profile> profiles) {
        return new Selection(profiles.size()==1 ? "Single language" : "Multiple languages",profiles,profiles.size()>1,true);
    }
    private Selection languages() throws IOException, BackingStoreException {
        var dialog = new LanguageDialog(shell,last);
        if (dialog.open()!=Window.OK || dialog.checked.isEmpty()) return null;
        List<Catalog.Profile> chosen = Catalog.profiles().stream().filter(dialog.checked::contains).toList();
        String keep = pick("Language selection","Remember these languages",List.of("Use Once","Save Preset"));
        if (keep == null) return null;
        if (keep.equals("Save Preset")) {
            Properties presets = read();
            var name = new InputDialog(shell,"Save Preset","Enter a name for this selection","",
                v -> v.isBlank() || presets.stringPropertyNames().stream().anyMatch(k -> k.equalsIgnoreCase(v.trim()))
                ? "Enter a new, nonempty name." : null);
            if (name.open()!=Window.OK) return null;
            presets.setProperty(name.getValue().trim(),String.join("\n",chosen.stream().map(Catalog.Profile::label).toList()));
            write(presets);
        }
        return manual(chosen);
    }
    private static final String ID = "org.albatany.activitylab.eclipse";
    private static Properties read() throws IOException {
        Properties values = new Properties();
        values.load(new StringReader(UserScope.INSTANCE.getNode(ID).get("languagePresets","")));
        return values;
    }
    private static void write(Properties values) throws IOException, BackingStoreException {
        var out = new StringWriter(); values.store(out,null);
        var node = UserScope.INSTANCE.getNode(ID); node.put("languagePresets",out.toString()); node.flush();
    }
    private Selection saved() throws IOException, BackingStoreException {
        Properties presets = read();
        if (presets.isEmpty()) { MessageDialog.openInformation(shell,"Saved Presets","Save a selection from Pick Languages first."); return null; }
        String name = pick("Saved Presets","Choose a saved selection",presets.stringPropertyNames().stream().sorted(String.CASE_INSENSITIVE_ORDER).toList());
        if (name == null) return null;
        String action = pick("Saved Presets",name,List.of("Use Preset","Delete Preset"));
        if (action == null) return null;
        if (action.equals("Delete Preset")) {
            if (MessageDialog.openConfirm(shell,"Delete Preset","Delete “"+name+"”?")) { presets.remove(name); write(presets); }
            return null;
        }
        List<String> labels = List.of(presets.getProperty(name).split("\n"));
        var profiles = labels.stream().map(label -> Catalog.profiles().stream().filter(p -> p.label().equals(label)).findFirst()
             .orElseThrow(() -> new IllegalStateException("A saved language is unavailable."))).toList();
        return new Selection(name,profiles,profiles.size()>1,false);
    }
    private static final class LanguageDialog extends org.eclipse.jface.dialogs.Dialog {
        final Set<Catalog.Profile> checked;
        private Table table;
        private Text query;
        private Label count;
        LanguageDialog(Shell shell,List<Catalog.Profile> last) { super(shell); this.checked = new LinkedHashSet<>(last); }
        @Override protected void configureShell(Shell shell) { super.configureShell(shell); shell.setText("Pick Languages"); }
        @Override protected Point getInitialSize() { return new Point(540,490); }
        @Override protected Control createDialogArea(Composite parent) {
            var box = (Composite) super.createDialogArea(parent);
            new Label(box,SWT.NONE).setText("Search by language, extension or category");
            query = new Text(box,SWT.SEARCH | SWT.ICON_CANCEL | SWT.BORDER);
            query.setLayoutData(new GridData(SWT.FILL,SWT.CENTER,true,false));
            table = new Table(box,SWT.BORDER | SWT.CHECK | SWT.V_SCROLL | SWT.SINGLE);
            table.setLayoutData(new GridData(SWT.FILL,SWT.FILL,true,true));
            count = new Label(box,SWT.NONE);
            count.setLayoutData(new GridData(SWT.FILL,SWT.CENTER,true,false));
            query.addModifyListener(e -> refresh());
            table.addListener(SWT.Selection,e -> {
                if (e.detail != SWT.CHECK) return;
                var row = (TableItem)e.item; var profile = (Catalog.Profile)row.getData();
                if (row.getChecked()) checked.add(profile); else checked.remove(profile);
                updateCount();
            });
            refresh();
            return box;
        }
        @Override protected void createButtonsForButtonBar(Composite parent) { super.createButtonsForButtonBar(parent); updateCount(); }
        void updateCount() {
            count.setText(checked.size()+" selected");
            var ok = getButton(IDialogConstants.OK_ID);
            if (ok != null) ok.setEnabled(!checked.isEmpty());
        }
        void refresh() {
            String q = query.getText().trim().toLowerCase(Locale.ROOT); table.removeAll();
            for (var p : Catalog.profiles()) {
                String label = p.label()+"  ·  "+p.ext()+"  ·  "+p.category();
                if (!label.toLowerCase(Locale.ROOT).contains(q)) continue;
                var row = new TableItem(table,SWT.NONE); row.setData(p); row.setText(label); row.setChecked(checked.contains(p));
            }
            updateCount();
        }
    }
}
