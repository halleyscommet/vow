package us.dingl.VowSMPPlugin;

public enum ConfigKey {

    LEADERBOARD_ENABLED("leaderboard-enabled"),
    LEADERBOARD_X("leaderboard-position.x"),
    LEADERBOARD_Y("leaderboard-position.y"),
    LEADERBOARD_Z("leaderboard-position.z"),
    KILLS_LEADERBOARD_ENABLED("kills-leaderboard-enabled"),
    KILLS_LEADERBOARD_X("kills-leaderboard-position.x"),
    KILLS_LEADERBOARD_Y("kills-leaderboard-position.y"),
    KILLS_LEADERBOARD_Z("kills-leaderboard-position.z"),
    PLAYER_KILLS("player-kills"),
    LOGGED_PLAYERS("logged-players"),
    KILLED_PLAYERS("killed-players"),
    PLAYER_LIVES("player-lives"),
    LIVES_SHOWN("lives-shown"),
    PLAYER_VOWS("player-vows"),
    EXTRA_VOW_LIVES("extra-vow-lives"),
    GURU_TRUSTED("guru-trusted"),
    GURU2_TRUSTED("guru2-trusted"),
    JAX_TRUSTED("jax-trusted"),
    MYTHICS("mythics"),
    ITEM_COOLDOWNS("item-cooldowns"),
    MYTHIC_BROADCAST("mythic-transfer.broadcast"),
    MYTHIC_SOUND("mythic-transfer.sound"),
    MACE_COOLDOWN("mace-cooldown"),
    BOUNTY_HOLDERS("bounty-holders"),
    HUNT_ACTIVE("hunt-active"),
    HUNT_TARGETS("hunt-targets"),
    CULLING_ACTIVE("culling.active"),
    CULLING_PAUSED("culling.paused"),
    CULLING_PLAYERS("culling.players"),
    CULLING_TIER_POINTS("culling.tier-points"),
    CULLING_SHOP("culling.shop"),
    CULLING_WEBHOOK("culling.webhook"),
    CULLING_LEADERBOARD_ENABLED("culling.board.enabled"),
    CULLING_LEADERBOARD_X("culling.board.x"),
    CULLING_LEADERBOARD_Y("culling.board.y"),
    CULLING_LEADERBOARD_Z("culling.board.z"),
    UPDATE_REPO("update-repo"),
    RESOURCE_PACK_SOURCE("resource-pack.source"),
    RESOURCE_PACK_URL("resource-pack.url"),
    RESOURCE_PACK_HASH("resource-pack.hash");

    private final String path;

    ConfigKey(String path) {
        this.path = path;
    }

    public String getPath() {
        return path;
    }
}