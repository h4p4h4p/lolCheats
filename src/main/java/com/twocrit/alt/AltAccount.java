package com.twocrit.alt;

import java.nio.charset.Charset;
import java.util.UUID;

/** One saved account. Microsoft accounts keep a refresh token; offline ones only a name. */
public final class AltAccount {

    public static final String TYPE_OFFLINE = "offline";
    public static final String TYPE_MSA = "msa";

    private final String type;
    private String name;
    private String uuid;
    private String refreshToken;

    public AltAccount(String type, String name, String uuid, String refreshToken) {
        this.type = type;
        this.name = name;
        this.uuid = uuid;
        this.refreshToken = refreshToken;
    }

    public static AltAccount offline(String name) {
        return new AltAccount(TYPE_OFFLINE, name, offlineUuid(name), null);
    }

    public static AltAccount microsoft(String name, String uuid, String refreshToken) {
        return new AltAccount(TYPE_MSA, name, uuid, refreshToken);
    }

    /** The same id a vanilla server gives an offline player, so items and data stay put. */
    public static String offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name)
                .getBytes(Charset.forName("UTF-8"))).toString();
    }

    public String getType() {
        return type;
    }

    public boolean isMicrosoft() {
        return TYPE_MSA.equals(type);
    }

    public String getName() {
        return name;
    }

    public String getUuid() {
        return uuid;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    /** Refreshes the name and id after a Microsoft login; the skin may have changed. */
    public void setIdentity(String name, String uuid) {
        this.name = name;
        this.uuid = uuid;
    }

    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    /** The label shown on the right of the account row. */
    public String getTypeLabel() {
        return isMicrosoft() ? "MSA" : "Offline";
    }
}
