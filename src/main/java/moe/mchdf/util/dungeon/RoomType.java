package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/** What a room of a floor is for. {@code word} names the type in commands and in the template folder. */
enum RoomType {
    START("시작", "start"),
    COMBAT("전투", "combat"),
    TREASURE("보물", "treasure"),
    SHOP("상점", "shop"),
    SECRET("비밀", "secret"),
    BOSS("보스", "boss");

    final String word;
    /** Folder under {@code dungeon/templates/} holding this type's hand-built rooms. */
    final String folder;

    RoomType(String word, String folder) {
        this.word = word;
        this.folder = folder;
    }

    static @Nullable RoomType byWord(String word) {
        for (RoomType type : values()) {
            if (type.word.equals(word) || type.folder.equalsIgnoreCase(word)) {
                return type;
            }
        }
        return null;
    }
}
