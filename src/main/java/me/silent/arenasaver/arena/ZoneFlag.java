package me.silent.arenasaver.arena;

import java.util.Locale;

public enum ZoneFlag {
    PVP("pvp", "PvP"),
    SWORDS_ONLY("swords-only", "Swords only"),
    PLACE("place", "Place blocks"),
    BREAK("break", "Break blocks"),
    RESET("reset", "Auto restore");

    private final String id;
    private final String display;

    ZoneFlag(String id, String display) {
        this.id = id;
        this.display = display;
    }

    public String id() {
        return id;
    }

    public String display() {
        return display;
    }

    public static ZoneFlag fromId(String input) {
        String s = input.toLowerCase(Locale.ROOT).replace('_', '-');
        for (ZoneFlag flag : values()) {
            if (flag.id.equals(s)) return flag;
        }
        if (s.equals("swords") || s.equals("sword-only")) return SWORDS_ONLY;
        if (s.equals("destroy")) return BREAK;
        return null;
    }
}
