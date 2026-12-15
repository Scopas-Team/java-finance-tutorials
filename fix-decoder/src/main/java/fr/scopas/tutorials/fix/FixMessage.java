package fr.scopas.tutorials.fix;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One FIX message read from a log, with what the checks found. */
public final class FixMessage {

    /** One tag=value field. */
    public record Field(int tag, String value) {
    }

    /**
     * The version of a message. rank: 2 to 6 for FIX 4.0 to 4.4; for FIXT.1.1 the ApplVerID (7 = FIX 5.0, 9 = FIX 5.0 SP2);
     * 0 when the BeginString is not standard. dict: the counterparty's dictionary the message is checked against, or null.
     */
    public record Version(String begin, String appl, String label, int rank, FixDict dict) {
        public Version(String begin, String appl, String label, int rank) {
            this(begin, appl, label, rank, null);
        }

        public Version withDict(FixDict d) {
            return new Version(begin, appl, label, rank, d);
        }
    }

    /** A problem found: level error, warn or info; code as in the browser tool; details such as the tag. */
    public record Issue(String level, String code, Map<String, Object> vars) {
        public Integer tag() {
            return vars.get("tag") instanceof Integer t ? t : null;
        }
    }

    final int n;
    final char delim;
    final List<Field> fields;
    final List<String> malformed;
    final boolean complete;
    final String prefix;
    String dir;
    String type;
    Version version;
    Double time;
    final List<Issue> issues = new ArrayList<>();
    Integer ref;

    FixMessage(int n, char delim, List<Field> fields, List<String> malformed, boolean complete, String prefix) {
        this.n = n;
        this.delim = delim;
        this.fields = fields;
        this.malformed = malformed;
        this.complete = complete;
        this.prefix = prefix;
    }

    /** Position in the log, from 1. */
    public int n() {
        return n;
    }

    /** The delimiter read in the log (SOH, |, ^...). */
    public char delim() {
        return delim;
    }

    public List<Field> fields() {
        return fields;
    }

    /** Text found where a field was expected. */
    public List<String> malformed() {
        return malformed;
    }

    /** True when the message ends with CheckSum (10). */
    public boolean complete() {
        return complete;
    }

    /** What the log line had before 8= (a timestamp, IN/OUT...). */
    public String prefix() {
        return prefix;
    }

    /** SenderCompID>TargetCompID. */
    public String dir() {
        return dir;
    }

    /** MsgType (35). */
    public String type() {
        return type;
    }

    public Version version() {
        return version;
    }

    /** SendingTime (52) in milliseconds since 1970, or null. */
    public Double time() {
        return time;
    }

    public List<Issue> issues() {
        return issues;
    }

    /** For a reject (35=3 or j): the n of the message it rejects, or null. */
    public Integer ref() {
        return ref;
    }

    /** The value of the first field with this tag, or null. */
    public String get(int tag) {
        for (Field f : fields) {
            if (f.tag() == tag) {
                return f.value();
            }
        }
        return null;
    }
}
