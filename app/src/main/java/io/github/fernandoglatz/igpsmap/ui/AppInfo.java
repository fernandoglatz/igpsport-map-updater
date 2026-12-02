package io.github.fernandoglatz.igpsmap.ui;

import io.github.fernandoglatz.igpsmap.update.Version;
import java.util.Optional;

/** Name and version shown in the window. */
final class AppInfo {

    static final String NAME = "IGPSPORT Map Updater";
    static final String PROJECT_URL = "https://github.com/fernandoglatz/igpsport-map-updater";

    private AppInfo() {
    }

    /** "IGPSPORT Map Updater 1.2.0", or just the name when run from source. */
    static String windowTitle(Optional<Version> version) {
        return version.map(v -> NAME + " " + v).orElse(NAME);
    }

    /** Footer text: "Version 1.2.0", or "Development build" when run from source. */
    static String versionLabel(Optional<Version> version) {
        return version.map(v -> "Version " + v).orElse("Development build");
    }

    /** Body of the About dialog: version, where data and settings live, and the project page. */
    static String about(Optional<Version> version, java.nio.file.Path dataFolder, java.nio.file.Path settingsFile) {
        return versionLabel(version) + "\n\n"
                + "Regenerates the offline maps of IGPSPORT cycling computers from current OpenStreetMap data.\n\n"
                + "Data folder: " + dataFolder + "\n"
                + "Settings: " + settingsFile + "\n\n"
                + PROJECT_URL + "\n"
                + "Map data © OpenStreetMap contributors. Background map: Natural Earth.";
    }
}
