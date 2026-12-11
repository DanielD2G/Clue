package com.limelight.binding.input;

// CLUE: copied from Artemis (ClassicOldSong/moonlight-android, GPL-3.0); GameMenu lives in com.clue.menu

import com.clue.menu.GameMenu;

import java.util.List;

/**
 * Description
 * Date: 2024-01-16
 * Time: 15:26
 * User: Genng(genng1991@gmail.com)
 */
public interface GameInputDevice {

    /**
     * @return list of device specific game menu options, e.g. configure a controller's mouse mode
     */
    List<GameMenu.MenuOption> getGameMenuOptions();

    // CLUE: the controller's name for the quick menu's Controller section; null when unknown
    default String getClueName() {
        return null;
    }
}