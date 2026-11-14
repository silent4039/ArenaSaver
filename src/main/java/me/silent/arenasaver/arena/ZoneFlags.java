package me.silent.arenasaver.arena;

public final class ZoneFlags {

    private boolean pvp;
    private boolean swordsOnly;
    private boolean place;
    private boolean breakBlocks;
    private boolean reset;

    public ZoneFlags(boolean pvp, boolean swordsOnly, boolean place, boolean breakBlocks, boolean reset) {
        this.pvp = pvp;
        this.swordsOnly = swordsOnly;
        this.place = place;
        this.breakBlocks = breakBlocks;
        this.reset = reset;
    }

    public ZoneFlags copy() {
        return new ZoneFlags(pvp, swordsOnly, place, breakBlocks, reset);
    }

    public boolean get(ZoneFlag flag) {
        return switch (flag) {
            case PVP -> pvp;
            case SWORDS_ONLY -> swordsOnly;
            case PLACE -> place;
            case BREAK -> breakBlocks;
            case RESET -> reset;
        };
    }

    public void set(ZoneFlag flag, boolean value) {
        switch (flag) {
            case PVP -> pvp = value;
            case SWORDS_ONLY -> swordsOnly = value;
            case PLACE -> place = value;
            case BREAK -> breakBlocks = value;
            case RESET -> reset = value;
        }
    }

    public boolean pvp() {
        return pvp;
    }

    public boolean swordsOnly() {
        return swordsOnly;
    }

    public boolean place() {
        return place;
    }

    public boolean breakBlocks() {
        return breakBlocks;
    }

    public boolean reset() {
        return reset;
    }
}
