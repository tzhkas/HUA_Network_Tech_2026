package gr.hua.lego.protocol;

public record LegoCommand(
        String name,
        String[] arguments,
        String rawLine
) {
    public static LegoCommand parse(String line) {
        if (line == null || line.trim().isEmpty()) {
            return null;
        }
        String trimmed = line.trim();
        String[] parts = trimmed.split("\\s+");
        String name = parts[0].toUpperCase();
        String[] args = new String[parts.length - 1];
        System.arraycopy(parts, 1, args, 0, args.length);
        return new LegoCommand(name, args, trimmed);
    }

    public String getArgument(int index, String defaultValue) {
        if (arguments != null && index >= 0 && index < arguments.length) {
            return arguments[index];
        }
        return defaultValue;
    }
}
