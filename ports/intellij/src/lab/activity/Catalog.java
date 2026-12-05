package lab.activity;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class Catalog {
    public record Profile(String label, String ext, String category, boolean json,
                          String header, String footer, List<String> stems, List<String> forms) {
        public Profile {
            stems = List.copyOf(stems);
            forms = List.copyOf(forms);
        }
        public String fileName() {
            var random = ThreadLocalRandom.current();
            String suffix = String.format(Locale.ROOT, "_%06x", random.nextInt(1 << 24));
            return stems.get(random.nextInt(stems.size())) + suffix + ext;
        }
        @Override public String toString() { return label; }
    }

    public record Mode(String title, String icon, String category, String summary, List<Profile> profiles) {
        public Mode { profiles = List.copyOf(profiles); }
        @Override public String toString() { return title; }
    }

    private static final List<Profile> PROFILES;
    private static final List<Mode> MODES;
    static final List<String> NOUNS;
    static final List<String> MEASURES;

    static {
        try (InputStream stream = Objects.requireNonNull(Catalog.class.getResourceAsStream("catalog.xml"),
                "Missing bundled catalog.xml")) {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            Element root = factory.newDocumentBuilder().parse(stream).getDocumentElement();
            NOUNS = strings(root, "noun");
            MEASURES = strings(root, "measure");
            var profiles = new LinkedHashMap<String, Profile>();
            for (Element p : elements(root, "profile")) {
                var profile = new Profile(p.getAttribute("label"), p.getAttribute("ext"), p.getAttribute("category"),
                        Boolean.parseBoolean(p.getAttribute("json")), strings(p, "header").get(0),
                        strings(p, "footer").get(0), strings(p, "stem"), strings(p, "form"));
                if (profiles.put(profile.label(), profile) != null) {
                    throw new IllegalStateException("Duplicate profile: " + profile.label());
                }
            }
            PROFILES = List.copyOf(profiles.values());
            var modes = new ArrayList<Mode>();
            for (Element m : elements(root, "mode")) {
                var members = strings(m, "member").stream().map(label ->
                        Objects.requireNonNull(profiles.get(label), "Unknown profile: " + label)).toList();
                modes.add(new Mode(m.getAttribute("title"), m.getAttribute("icon"), m.getAttribute("category"),
                        m.getAttribute("summary"), members));
            }
            MODES = List.copyOf(modes);
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Catalog() {}
    public static List<Profile> profiles() { return PROFILES; }
    public static List<Mode> modes() { return MODES; }

    private static List<Element> elements(Element root, String tag) {
        NodeList nodes = root.getElementsByTagName(tag);
        var result = new ArrayList<Element>(nodes.getLength());
        for (int i = 0; i < nodes.getLength(); i++) result.add((Element) nodes.item(i));
        return result;
    }

    private static List<String> strings(Element root, String tag) {
        return elements(root, tag).stream().map(Element::getTextContent).toList();
    }
}
