-- ============================================================================
-- LEGOSYNC Protocol Wireshark Lua Dissector
-- Harokopio University of Athens (HUA) - Internet Technologies (DIT 315)
-- Direction A (Custom Application Protocol) Bonus Dissector
-- ============================================================================

local legosync_proto = Proto("legosync", "LEGOSYNC Protocol")

-- Protocol Fields Definition
local f_type        = ProtoField.string("legosync.type", "Message Type")
local f_command     = ProtoField.string("legosync.command", "Command")
local f_status_code = ProtoField.uint32("legosync.status", "Status Code")
local f_room        = ProtoField.string("legosync.room", "Room Code")
local f_player      = ProtoField.string("legosync.player", "Player Name")
local f_slot        = ProtoField.uint32("legosync.slot", "Builder Slot")
local f_step        = ProtoField.uint32("legosync.step", "Step Number")
local f_pdf_len     = ProtoField.uint32("legosync.pdf_len", "PDF Payload Length (bytes)")
local f_pdf_data    = ProtoField.bytes("legosync.pdf_data", "PDF Binary Data")
local f_raw_header  = ProtoField.string("legosync.raw_header", "Header Line")

legosync_proto.fields = {
    f_type, f_command, f_status_code, f_room, f_player,
    f_slot, f_step, f_pdf_len, f_pdf_data, f_raw_header
}

local KNOWN_COMMANDS = {
    LIST_SETS   = true,
    CREATE_ROOM = true,
    JOIN        = true,
    STEP_DONE   = true,
    ROOM_STATUS = true,
    QUIT        = true
}

function legosync_proto.dissector(buffer, pinfo, tree)
    local len = buffer:len()
    if len == 0 then return end

    pinfo.cols.protocol = "LEGOSYNC"

    local subtree = tree:add(legosync_proto, buffer(), "LEGOSYNC Protocol")

    -- Check if UDP Discovery
    local first_bytes = buffer(0, math.min(17, len)):string()
    if first_bytes:find("DISCOVER_LEGOSYNC", 1, true) then
        pinfo.cols.info = "[DISCOVERY] Broadcast: DISCOVER_LEGOSYNC"
        subtree:add(f_type, "UDP Discovery Broadcast")
        subtree:add(f_raw_header, buffer():string())
        return
    elseif first_bytes:find("OFFER_LEGOSYNC", 1, true) then
        local raw = buffer():string():gsub("[\r\n]+$", "")
        pinfo.cols.info = "[DISCOVERY] Offer: " .. raw
        subtree:add(f_type, "UDP Discovery Offer")
        subtree:add(f_raw_header, raw)
        return
    end

    -- Detect raw PDF binary header or continuation TCP segments
    local raw_str = buffer():string()
    if raw_str:sub(1, 5) == "%PDF-" then
        subtree:add(f_type, "PDF Binary Data")
        subtree:add(f_pdf_data, buffer(0, len))
        pinfo.cols.info = string.format("[PDF STREAM] Header + %d bytes", len)
        return
    end

    -- TCP Dissection: Read first text line up to newline
    local newline_pos = raw_str:find("\n", 1, true)
    local header_line = ""
    local header_len = 0

    if newline_pos then
        header_line = raw_str:sub(1, newline_pos - 1):gsub("\r", "")
        header_len = newline_pos
    else
        header_line = raw_str:gsub("\r", "")
        header_len = len
    end

    -- Response parsing (starts with 3-digit status code, e.g., 200, 201, 400, 404, 409)
    local status = header_line:match("^(%d%d%d)%s")
    if not status then
        status = header_line:match("^(%d%d%d)$")
    end

    if status then
        local code = tonumber(status)
        subtree:add(f_raw_header, header_line)
        subtree:add(f_type, "Server Response")
        if code then subtree:add(f_status_code, code) end

        pinfo.cols.info = header_line

        -- Check for PDF binary payload (BYTES=<len>)
        local bytes_str = header_line:match("BYTES=(%d+)")
        if bytes_str then
            local pdf_len = tonumber(bytes_str)
            if pdf_len then subtree:add(f_pdf_len, pdf_len) end

            if len > header_len then
                local actual_pdf_len = len - header_len
                subtree:add(f_pdf_data, buffer(header_len, actual_pdf_len))
            end
        end

        local slot_str = header_line:match("SLOT=(%d+)")
        if slot_str and tonumber(slot_str) then
            subtree:add(f_slot, tonumber(slot_str))
        end

        local room_str = header_line:match("ROOM=(%w+)")
        if room_str then
            subtree:add(f_room, room_str)
        end
        return
    end

    -- Client command parsing (supports underscores: LIST_SETS, CREATE_ROOM, STEP_DONE, ROOM_STATUS)
    local cmd, rest = header_line:match("^([%a_]+)%s*(.*)")
    if cmd and KNOWN_COMMANDS[cmd] then
        subtree:add(f_raw_header, header_line)
        subtree:add(f_type, "Client Command")
        subtree:add(f_command, cmd)
        pinfo.cols.info = header_line

        if cmd == "JOIN" then
            local room, player = rest:match("(%S+)%s+(%S+)")
            if room then subtree:add(f_room, room) end
            if player then subtree:add(f_player, player) end
        elseif cmd == "CREATE_ROOM" then
            local set_id, builders = rest:match("(%S+)%s+(%d+)")
            if set_id then subtree:add(f_room, "SET:" .. set_id) end
            if builders and tonumber(builders) then subtree:add(f_slot, tonumber(builders)) end
        elseif cmd == "STEP_DONE" then
            local room, slot, step = rest:match("(%S+)%s+(%d+)%s+(%d+)")
            if room then subtree:add(f_room, room) end
            if slot and tonumber(slot) then subtree:add(f_slot, tonumber(slot)) end
            if step and tonumber(step) then subtree:add(f_step, tonumber(step)) end
        elseif cmd == "ROOM_STATUS" then
            local room = rest:match("(%S+)")
            if room then subtree:add(f_room, room) end
        end
        return
    end

    -- LIST_SETS item row (e.g. "10334|Retro Radio|8|262|200")
    if header_line:match("^%w+|.+|%d+|%d+|%d+") then
        subtree:add(f_raw_header, header_line)
        subtree:add(f_type, "Server Set Metadata")
        pinfo.cols.info = "[SET] " .. header_line
        return
    end

    -- Otherwise: TCP continuation segment of a binary PDF transfer
    subtree:add(f_type, "PDF Binary Continuation")
    subtree:add(f_pdf_data, buffer(0, len))
    pinfo.cols.info = string.format("[PDF DATA] %d bytes", len)
end

-- Register dissector to TCP port 9000 and UDP port 9001
local tcp_port = DissectorTable.get("tcp.port")
tcp_port:add(9000, legosync_proto)
tcp_port:add(9876, legosync_proto) -- test port

local udp_port = DissectorTable.get("udp.port")
udp_port:add(9001, legosync_proto)
udp_port:add(9877, legosync_proto) -- test port
