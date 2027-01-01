package com.reelpulse.app;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

/**
 * The three selectable Virtual Pet companions in ReelCompanion.
 */
public enum PetType {
    NYX("NYX", R.string.pet_nyx_name, R.string.pet_nyx_role),
    BUD("BUD", R.string.pet_bud_name, R.string.pet_bud_role),
    NEO("NEO", R.string.pet_neo_name, R.string.pet_neo_role);

    private final String id;
    @StringRes
    private final int nameRes;
    @StringRes
    private final int roleRes;

    PetType(@NonNull String id, @StringRes int nameRes, @StringRes int roleRes) {
        this.id = id;
        this.nameRes = nameRes;
        this.roleRes = roleRes;
    }

    @NonNull
    public String getId() {
        return id;
    }

    @StringRes
    public int getNameRes() {
        return nameRes;
    }

    @StringRes
    public int getRoleRes() {
        return roleRes;
    }

    @NonNull
    public static PetType fromId(@Nullable String id) {
        if (id != null) {
            for (PetType type : values()) {
                if (type.id.equalsIgnoreCase(id)) {
                    return type;
                }
            }
        }
        return NYX;
    }
}
