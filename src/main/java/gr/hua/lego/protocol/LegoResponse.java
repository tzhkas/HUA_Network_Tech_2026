package gr.hua.lego.protocol;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LegoResponse {

    private final int statusCode;
    private final String statusText;
    private final String rawLine;
    private final Map<String, String> attributes = new HashMap<>();
    private byte[] binaryPayload;

    private static final Pattern ATTR_PATTERN = Pattern.compile("(\\w+)=(?:\"([^\"]*)\"|(\\S+))");

    public LegoResponse(int statusCode, String statusText, String rawLine) {
        this.statusCode = statusCode;
        this.statusText = statusText;
        this.rawLine = rawLine;
        parseAttributes(rawLine);
    }

    private void parseAttributes(String line) {
        Matcher matcher = ATTR_PATTERN.matcher(line);
        while (matcher.find()) {
            String key = matcher.group(1).toUpperCase();
            String value = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            attributes.put(key, value);
        }
    }

    public static LegoResponse parse(String line) {
        if (line == null || line.trim().isEmpty()) {
            return null;
        }
        String trimmed = line.trim();
        String[] parts = trimmed.split("\\s+", 2);
        int code = Integer.parseInt(parts[0]);
        String text = parts.length > 1 ? parts[1] : "";
        return new LegoResponse(code, text, trimmed);
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getStatusText() {
        return statusText;
    }

    public String getRawLine() {
        return rawLine;
    }

    public String getAttribute(String key) {
        return attributes.get(key.toUpperCase());
    }

    public int getIntAttribute(String key, int defaultValue) {
        String val = getAttribute(key);
        if (val == null) return defaultValue;
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public byte[] getBinaryPayload() {
        return binaryPayload;
    }

    public void setBinaryPayload(byte[] binaryPayload) {
        this.binaryPayload = binaryPayload;
    }

    public boolean isSuccess() {
        return statusCode >= 200 && statusCode < 300;
    }

    @Override
    public String toString() {
        return rawLine;
    }
}
