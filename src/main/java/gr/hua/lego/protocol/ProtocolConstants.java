package gr.hua.lego.protocol;

public final class ProtocolConstants {

    private ProtocolConstants() {}

    public static final String PROTOCOL_VERSION = "LEGOSYNC/1.0";
    public static final int DEFAULT_TCP_PORT = 9000;
    public static final int DEFAULT_UDP_PORT = 9001;

    // UDP Discovery Strings
    public static final String UDP_DISCOVER_MAGIC = "DISCOVER_LEGOSYNC";
    public static final String UDP_OFFER_PREFIX = "OFFER_LEGOSYNC";

    // Client Commands
    public static final String CMD_LIST_SETS = "LIST_SETS";
    public static final String CMD_CREATE_ROOM = "CREATE_ROOM";
    public static final String CMD_JOIN = "JOIN";
    public static final String CMD_STEP_DONE = "STEP_DONE";
    public static final String CMD_ROOM_STATUS = "ROOM_STATUS";
    public static final String CMD_QUIT = "QUIT";

    // Status Codes
    public static final int STATUS_OK = 200;
    public static final int STATUS_CREATED = 201;
    public static final int STATUS_BAD_REQUEST = 400;
    public static final int STATUS_NOT_FOUND = 404;
    public static final int STATUS_CONFLICT = 409;
}
