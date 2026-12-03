package lab.activity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Generated content for one file. A batch becomes current only after the editor saves it. */
public final class Engine {
    private record Row(String body, int units) {}
    private record State(List<Row> rows, String text, int units) {}
    public static final class Batch {
        private final State previous, next;
        private final String base;
        private final int added, removed;

        private Batch(State previous, State next, String base, int added, int removed) {
            this.previous = previous;
            this.next = next;
            this.base = base;
            this.added = added;
            this.removed = removed;
        }
        public String base() { return base; }
        public String text() { return next.text(); }
        public int added() { return added; }
        public int removed() { return removed; }
    }

    private static final String MARKER = "Activity Lab generated this sample for a local simulation.";
    private static final Pattern FIELD = Pattern.compile("\\{(snake|camel|type|upper|kebab|title|words|n|a|b|plus|bits)\\}");
    private final Catalog.Profile profile;
    private final IntUnaryOperator random;
    private State state;

    public Engine(Catalog.Profile profile) {
        this(profile, bound -> ThreadLocalRandom.current().nextInt(bound));
    }

    Engine(Catalog.Profile profile, IntUnaryOperator random) {
        this.profile = profile;
        this.random = random;
        state = new State(List.of(), render(List.of()), 0);
    }

    public String text() { return state.text(); }

    public Batch next(boolean automatic, int add, int remove, IntSupplier nextSequence) {
        var retained = new ArrayList<>(state.rows());
        int removed = 0;
        if (automatic || remove >= state.units()) {
            removed = state.units();
            retained.clear();
        } else if (remove == 1) {
            for (int i = 0; i < retained.size(); i++) {
                if (retained.get(i).units() == 1) {
                    retained.remove(i);
                    removed = 1;
                    break;
                }
            }
            if (removed != 1) throw new IllegalStateException("Missing single-line record.");
        } else {
            throw new IllegalArgumentException("Unsupported removal count: " + remove);
        }
        String base = render(retained);
        int added = 0;
        if (automatic) {
            if (state.rows().isEmpty()) {
                Row row = generate(nextSequence.getAsInt(), Integer.MAX_VALUE);
                retained.add(row);
                added = row.units();
            }
        } else {
            if (!((add == 4 && (remove == 1 || remove == 4)) || (add == 8 && remove == 1))) {
                throw new IllegalArgumentException("Unknown edit pattern.");
            }
            while (added < add) {
                // Reserve a standalone line for the next growing batch to retire.
                int budget = remove == 1 && added == 0 ? 1 : add - added;
                Row row = generate(nextSequence.getAsInt(), budget);
                retained.add(row);
                added += row.units();
            }
        }
        var next = new State(List.copyOf(retained), render(retained), state.units() + added - removed);
        return new Batch(state, next, base, added, removed);
    }

    public void commit(Batch batch) {
        if (batch.previous != state) throw new IllegalStateException("This batch is no longer current.");
        state = batch.next;
    }

    private String render(List<Row> rows) {
        if (!profile.json()) {
            var out = new StringBuilder(profile.header());
            for (Row row : rows) out.append(row.body());
            return out.append(profile.footer()).toString();
        }
        var out = new StringBuilder("{\n  \"_activity_lab\": \"").append(MARKER)
                .append("\",\n  \"entries\": [");
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) out.append(',');
            out.append("\n    {\n      \"index\": ").append(i + 1).append(",\n")
                    .append(rows.get(i).body()).append("\n    }");
        }
        if (!rows.isEmpty()) out.append("\n  ");
        return out.append("]\n}\n").toString();
    }

    private String pick(List<String> values) {
        return values.get(random.applyAsInt(values.size()));
    }

    private static String capitalized(String value) {
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private Row generate(int sequence, int budget) {
        String noun = pick(Catalog.NOUNS);
        String measure = pick(Catalog.MEASURES);
        int a = 12 + random.applyAsInt(80);
        int b = 2 + random.applyAsInt(9);
        String snake = noun + "_" + measure + "_" + sequence;
        String camel = noun + capitalized(measure) + sequence;
        if (profile.json()) {
            int variant = random.applyAsInt(3);
            String field = switch (variant) {
                case 0 -> "\"limit\": " + a;
                case 1 -> "\"samples\": [\n        " + b + ",\n        " + a + "\n      ]";
                default -> "\"enabled\": " + (b % 2 == 0);
            };
            String label = variant == 1 ? camel : snake;
            return new Row("      \"label\": \"" + label + "\",\n      " + field, 1);
        }
        boolean whitespace = profile.label().equals("Whitespace");
        var fitting = profile.forms().stream()
                .filter(form -> whitespace || units(form) <= budget).toList();
        if (fitting.isEmpty()) throw new IllegalStateException("No sample fits the line budget for " + profile.label());
        String form = pick(fitting);
        String expanded = FIELD.matcher(form).replaceAll(match -> Matcher.quoteReplacement(switch (match.group(1)) {
            case "snake" -> snake;
            case "camel" -> camel;
            case "type" -> capitalized(camel);
            case "upper" -> snake.toUpperCase(Locale.ROOT);
            case "kebab" -> snake.replace('_', '-');
            case "title" -> capitalized(noun) + " " + measure;
            case "words" -> noun + " " + measure;
            case "n" -> Integer.toString(sequence);
            case "a" -> Integer.toString(a);
            case "b" -> Integer.toString(b);
            case "plus" -> "+".repeat(b);
            case "bits" -> " " + Integer.toBinaryString(a).replace('0', ' ').replace('1', '\t');
            default -> throw new IllegalStateException("Unknown field: " + match.group());
        }));
        return whitespace ? new Row(expanded, 1) : new Row(expanded + "\n", units(form));
    }

    // A final blank line in a template counts as an inserted line too.
    private static int units(String form) {
        return 1 + (int) form.chars().filter(c -> c == '\n').count();
    }
}
