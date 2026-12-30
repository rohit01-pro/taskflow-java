package taskflow;

/** Immutable task. {@code version} increases on every change and is used for optimistic locking. */
public record Task(long id, String title, String assignee, Status status, int version) {
    public enum Status {
        TODO, IN_PROGRESS, DONE;

        /** Allowed workflow: TODO <-> IN_PROGRESS <-> DONE (no skipping). */
        boolean canMoveTo(Status next) {
            return Math.abs(ordinal() - next.ordinal()) == 1;
        }
    }

    Task withStatus(Status next) {
        return new Task(id, title, assignee, next, version + 1);
    }

    public String toJson() {
        return "{\"id\":" + id + ",\"title\":\"" + escape(title) + "\",\"assignee\":\"" + escape(assignee)
                + "\",\"status\":\"" + status + "\",\"version\":" + version + "}";
    }

    static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.toString();
    }
}
