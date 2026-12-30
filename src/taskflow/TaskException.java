package taskflow;

/** A business error that maps directly to an HTTP status code. */
public class TaskException extends RuntimeException {
    public final int status;

    public TaskException(int status, String message) {
        super(message);
        this.status = status;
    }
}
