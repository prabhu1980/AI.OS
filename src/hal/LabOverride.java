// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Optional research values for the pipes AIOS already has.
 * A missing file means the phone's own readings are used.
 * The summary never includes coordinates.
 */
public final class LabOverride {
    public static final double LAB_LATITUDE = 0;
    public static final double LAB_LONGITUDE = 0;
    public static final float LAB_ACCURACY = 25f;

    private final boolean valid;
    private final Boolean airplane;
    private final Integer bars;
    private final Integer battery;
    private final Double latitude;
    private final Double longitude;
    private final Float accuracy;

    private LabOverride(boolean valid, Boolean airplane, Integer bars, Integer battery,
            Double latitude, Double longitude, Float accuracy) {
        this.valid = valid;
        this.airplane = airplane;
        this.bars = bars;
        this.battery = battery;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracy = accuracy;
    }

    public static LabOverride none() {
        return new LabOverride(true, null, null, null, null, null, null);
    }

    public static LabOverride invalid() {
        return new LabOverride(false, null, null, null, null, null, null);
    }

    public boolean valid() { return valid; }

    public boolean engaged() {
        return valid && (airplane != null || bars != null || battery != null || latitude != null);
    }

    public Boolean airplane() { return valid ? airplane : null; }
    public Integer bars() { return valid ? bars : null; }
    public Integer batteryPercent() { return valid ? battery : null; }
    public boolean hasFix() { return valid && latitude != null; }
    public double latitude() { return latitude; }
    public double longitude() { return longitude; }
    public float accuracy() { return accuracy; }

    /** Host, then 0, 2, 4, then the host again. The reset stays a null Integer. */
    public static Integer nextBars(Integer current) {
        if (current == null) return 0;
        if (current.intValue() == 0) return 2;
        if (current.intValue() == 2) return 4;
        return null;
    }

    /** Host, then 15, 100, then the host again. The reset stays a null Integer. */
    public static Integer nextBattery(Integer current) {
        if (current == null) return 15;
        if (current.intValue() == 15) return 100;
        return null;
    }

    public LabOverride withAirplane(Boolean value) { return copy(value, bars, battery, latitude, longitude, accuracy); }
    public LabOverride withBars(Integer value) { return copy(airplane, value, battery, latitude, longitude, accuracy); }
    public LabOverride withBattery(Integer value) { return copy(airplane, bars, value, latitude, longitude, accuracy); }
    public LabOverride withLabFix(boolean on) {
        return on ? copy(airplane, bars, battery, LAB_LATITUDE, LAB_LONGITUDE, LAB_ACCURACY)
                : copy(airplane, bars, battery, null, null, null);
    }

    public HostFacts apply(HostFacts facts) {
        if (facts == null) throw new IllegalArgumentException("facts");
        if (!engaged()) return facts;
        return HostFacts.builder()
                .airplane(airplane != null ? airplane : facts.airplane)
                .signalBars(bars != null ? bars : facts.signalBars)
                .packetData(facts.packetData)
                .rat(facts.rat)
                .accelerometer(facts.accelerometer)
                .gyroscope(facts.gyroscope)
                .magnetometer(facts.magnetometer)
                .barometer(facts.barometer)
                .proximity(facts.proximity)
                .light(facts.light)
                .stepCounter(facts.stepCounter)
                .locationFresh(latitude != null || facts.locationFresh)
                .cameraBack(facts.cameraBack)
                .cameraFront(facts.cameraFront)
                .microphone(facts.microphone)
                .speaker(facts.speaker)
                .wifiOn(facts.wifiOn)
                .bluetoothOn(facts.bluetoothOn)
                .nfcPresent(facts.nfcPresent)
                .vibrator(facts.vibrator)
                .biometricHardware(facts.biometricHardware)
                .batteryPercent(battery != null ? battery : facts.batteryPercent)
                .charging(facts.charging)
                .powerSave(facts.powerSave)
                .brightness(facts.brightness)
                .nightDisplay(facts.nightDisplay)
                .build();
    }

    public String summary() {
        if (!valid) return "Lab file ignored.";
        if (!engaged()) return "Lab off. The phone's own readings are used.";
        StringBuilder text = new StringBuilder("Lab on.");
        if (airplane != null) text.append(airplane ? " Airplane on." : " Airplane off.");
        if (bars != null) text.append(" Bars ").append(bars).append('.');
        if (battery != null) text.append(" Battery ").append(battery).append("%.");
        if (latitude != null) text.append(" GPS is a lab fix, not this phone's position.");
        return text.toString();
    }

    public String render() {
        if (!valid) throw new IllegalStateException("invalid lab file");
        StringBuilder text = new StringBuilder("lab 1\n");
        if (airplane != null) text.append("airplane ").append(airplane ? "1" : "0").append('\n');
        if (bars != null) text.append("bars ").append(bars).append('\n');
        if (battery != null) text.append("battery ").append(battery).append('\n');
        if (latitude != null) {
            text.append(String.format(Locale.US, "fix %.6f %.6f %.1f\n", latitude, longitude, accuracy));
        }
        return text.toString();
    }

    public void store(Path file) throws IOException {
        if (file == null || Files.isSymbolicLink(file)) throw new IOException("lab path");
        if (!valid || !engaged()) {
            Files.deleteIfExists(file);
            return;
        }
        Path temp = file.resolveSibling(".aios-lab.txt.new");
        if (Files.isSymbolicLink(temp)) throw new IOException("lab path");
        Files.write(temp, render().getBytes(StandardCharsets.UTF_8));
        Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    public static LabOverride read(Path file) {
        try {
            if (file == null || !Files.exists(file)) return none();
            if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return invalid();
            if (Files.size(file) > 512) return invalid();
            return parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException bad) {
            return invalid();
        }
    }

    public static LabOverride parse(String text) {
        if (text == null) throw new IllegalArgumentException("empty lab file");
        Boolean airplane = null;
        Integer bars = null;
        Integer battery = null;
        Double latitude = null;
        Double longitude = null;
        Float accuracy = null;
        boolean header = false;
        for (String raw : text.split("\n", -1)) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (!header) {
                if (!"lab 1".equals(line)) throw new IllegalArgumentException("lab header");
                header = true;
                continue;
            }
            String[] parts = line.split(" ");
            switch (parts[0]) {
                case "airplane":
                    if (airplane != null || parts.length != 2) throw new IllegalArgumentException("airplane");
                    if ("1".equals(parts[1])) airplane = Boolean.TRUE;
                    else if ("0".equals(parts[1])) airplane = Boolean.FALSE;
                    else throw new IllegalArgumentException("airplane");
                    break;
                case "bars":
                    if (bars != null || parts.length != 2) throw new IllegalArgumentException("bars");
                    bars = integer(parts[1], 0, 4);
                    break;
                case "battery":
                    if (battery != null || parts.length != 2) throw new IllegalArgumentException("battery");
                    battery = integer(parts[1], 0, 100);
                    break;
                case "fix":
                    if (latitude != null || parts.length != 4) throw new IllegalArgumentException("fix");
                    latitude = Double.valueOf(parts[1]);
                    longitude = Double.valueOf(parts[2]);
                    accuracy = Float.valueOf(parts[3]);
                    if (!finite(latitude) || !finite(longitude) || !finite(accuracy))
                        throw new IllegalArgumentException("fix");
                    if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180 || !(accuracy > 0))
                        throw new IllegalArgumentException("fix");
                    break;
                default:
                    throw new IllegalArgumentException("unknown lab line");
            }
        }
        if (!header) throw new IllegalArgumentException("lab header");
        return new LabOverride(true, airplane, bars, battery, latitude, longitude, accuracy);
    }

    private LabOverride copy(Boolean airplane, Integer bars, Integer battery,
            Double latitude, Double longitude, Float accuracy) {
        return new LabOverride(true, airplane, bars, battery, latitude, longitude, accuracy);
    }

    private static int integer(String text, int low, int high) {
        int value = Integer.parseInt(text);
        if (value < low || value > high) throw new IllegalArgumentException("range");
        return value;
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
