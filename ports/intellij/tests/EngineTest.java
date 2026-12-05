package lab.activity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** Run with the compiled engine and resources/ on the classpath. */
public final class EngineTest {
    // Exported independently using recordFor() from the Activity Lab 5.2.0 JavaScript engine.
    private static final String SAMPLE_DIGEST = "a493188eb96ea4c365d8848444446e893a16acb5d71c8a3fea6bfbf8d81b23c9";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        check(Catalog.profiles().size() == 141, "Expected 141 profiles");
        check(Catalog.modes().size() == 44, "Expected 44 modes");
        Set<String> labels = new HashSet<>();
        var digest = MessageDigest.getInstance("SHA-256");
        for (var profile : Catalog.profiles()) {
            check(labels.add(profile.label()), "Duplicate language " + profile.label());
            var filename = Pattern.compile("[a-z_]+_[0-9a-f]{6}" + Pattern.quote(profile.ext()));
            check(filename.matcher(profile.fileName()).matches(), "Filename for " + profile.label());
            for (int i = 0; i < 16; i++) {
                final int sequence = i + 1;
                final double fraction = (i + 0.5) / 16.0;
                Engine model = new Engine(profile, bound -> (int) (bound * fraction));
                String initial = model.text();
                Engine.Batch first = model.next(true, 0, 0, () -> sequence);
                check(model.text().equals(initial) && first.base().equals(initial), "Automatic base");
                check(first.added() >= 1 && first.removed() == 0, "Automatic write counts");
                digest.update(first.text().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                model.commit(first);
                Engine.Batch clear = model.next(true, 0, 0, () -> { throw new AssertionError("Unexpected sequence"); });
                check(clear.base().equals(initial) && clear.text().equals(initial), "Automatic reset");
                check(clear.removed() == first.added() && clear.added() == 0, "Automatic clear counts");
                model.commit(clear);
                boolean stale = false;
                try { model.commit(first); } catch (IllegalStateException e) { stale = true; }
                check(stale, "Stale batch");
            }
            for (int[] ratio : new int[][]{{4, 4}, {4, 1}, {8, 1}}) {
                var sequence = new AtomicInteger();
                Engine model = new Engine(profile);
                String initial = model.text();
                for (int i = 0; i < 5; i++) {
                    String before = model.text();
                    var batch = model.next(false, ratio[0], ratio[1], sequence::incrementAndGet);
                    check(model.text().equals(before), "Planning changed the model");
                    check(batch.added() == ratio[0] && batch.removed() == (i == 0 ? 0 : ratio[1]),
                            "Typed counts for " + profile.label());
                    if (i == 0 || ratio[1] == 4) check(batch.base().equals(initial), "Balanced base");
                    model.commit(batch);
                    check(model.text().equals(batch.text()), "Committed text");
                }
            }
        }
        String fingerprint = HexFormat.of().formatHex(digest.digest());
        check(fingerprint.equals(SAMPLE_DIGEST), "Sample parity SHA-256: " + fingerprint);
        for (var mode : Catalog.modes()) {
            check(!mode.title().isBlank() && !mode.icon().isBlank() && !mode.category().isBlank(), "Mode metadata");
            check(!mode.profiles().isEmpty() && labels.containsAll(mode.profiles().stream()
                    .map(Catalog.Profile::label).toList()), "Mode membership");
        }
        System.out.println("PASS: 141 profiles, 44 modes, 2,256 byte-identical JavaScript sample outputs, all typed ratios and automatic cycles.");
    }
}
