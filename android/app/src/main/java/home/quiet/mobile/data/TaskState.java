package home.quiet.mobile.data;

/** Existing Room wire values. Recovery never means permission to replay a write. */
public enum TaskState {
    PREPARING, CONNECTING, AUTHORIZING, READING, RUNNING, SENT, WAITING_USER,
    COMPLETED, NOT_COMPLETED, FAILED, PARTIAL, UNKNOWN, INTERRUPTED;

    public static final String ACTIVE_SQL = "'PREPARING','CONNECTING','AUTHORIZING','READING','RUNNING'";
    public static final String READBACK_SQL = "'UNKNOWN','SENT','READING','PREPARING','RUNNING'";

    public static TaskState read(String value) {
        for (TaskState state : values()) if (state.name().equals(value)) return state;
        return UNKNOWN;
    }
    public boolean active() {
        return this == PREPARING || this == CONNECTING || this == AUTHORIZING || this == READING || this == RUNNING;
    }
    public boolean needsReadback(boolean write, boolean sent) {
        return write && sent && (this == UNKNOWN || this == SENT || this == READING || this == PREPARING || this == RUNNING);
    }
    public boolean resultAvailable() { return !active() && this != SENT && this != WAITING_USER; }
    public static TaskState interrupted(boolean write, boolean sent) { return write && sent ? UNKNOWN : INTERRUPTED; }
    public static TaskState failed(boolean sent, boolean confirmedNoChange, int committedMedia) {
        return sent && !confirmedNoChange ? UNKNOWN : committedMedia > 0 && confirmedNoChange ? PARTIAL : FAILED;
    }
}
