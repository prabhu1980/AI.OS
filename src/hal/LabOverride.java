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

    public static final double TOKYO_LATITUDE = 35.681236;
    public static final double TOKYO_LONGITUDE = 139.767125;
    public static final double SF_LATITUDE = 37.795500;
    public static final double SF_LONGITUDE = -122.393700;
    public static final double LONDON_LATITUDE = 51.508039;
    public static final double LONDON_LONGITUDE = -0.128069;

    private final boolean valid;
    private final Boolean airplane;
    private final Integer bars;
    private final Integer battery;
    private final String charge;
    private final String rat;
    private final Double latitude;
    private final Double longitude;
    private final Float accuracy;
    private final String place;
    private final boolean walk;

    private LabOverride(boolean valid, Boolean airplane, Integer bars, Integer battery, String charge,
            String rat, Double latitude, Double longitude, Float accuracy, String place, boolean walk) {
        this.valid = valid;
        this.airplane = airplane;
        this.bars = bars;
        this.battery = battery;
        this.charge = charge;
        this.rat = rat;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracy = accuracy;
        this.place = place;
        this.walk = walk;
    }

    public static LabOverride none() {
        return new LabOverride(true, null, null, null, null, null, null, null, null, null, false);
    }

    public static LabOverride invalid() {
        return new LabOverride(false, null, null, null, null, null, null, null, null, null, false);
    }

    /** 15% unplugged, one bar of LTE. */
    public static LabOverride lowBatteryWeakSignal() {
        return none().withAirplane(Boolean.FALSE).withBars(1).withRat("lte")
                .withBattery(15).withCharge("unplugged");
    }

    /** Airplane on, no bars, no service. */
    public static LabOverride airplaneMode() {
        return none().withAirplane(Boolean.TRUE).withBars(0).withRat("none");
    }

    /** Full battery on the charger, four bars of 5G. */
    public static LabOverride fullCharge5g() {
        return none().withAirplane(Boolean.FALSE).withBars(4).withRat("nr")
                .withBattery(100).withCharge("full");
    }

    public boolean valid() { return valid; }

    public boolean engaged() {
        return valid && (airplane != null || bars != null || battery != null || charge != null
                || rat != null || latitude != null || walk);
    }

    public Boolean airplane() { return valid ? airplane : null; }
    public Integer bars() { return valid ? bars : null; }
    public Integer batteryPercent() { return valid ? battery : null; }
    public String charge() { return valid ? charge : null; }
    public String rat() { return valid ? rat : null; }
    public boolean hasFix() { return valid && latitude != null; }
    public double latitude() { return latitude; }
    public double longitude() { return longitude; }
    public float accuracy() { return accuracy; }
    public String place() { return valid ? place : null; }
    public boolean walk() { return valid && walk; }

    /** Landmark origin for a simulated walk. Coordinates stay off the Hardware screen. */
    public double originLatitude() {
        if (!hasFix()) return LAB_LATITUDE;
        if ("tokyo".equals(place)) return TOKYO_LATITUDE;
        if ("sf".equals(place)) return SF_LATITUDE;
        if ("london".equals(place)) return LONDON_LATITUDE;
        if ("null".equals(place)) return LAB_LATITUDE;
        return latitude;
    }

    public double originLongitude() {
        if (!hasFix()) return LAB_LONGITUDE;
        if ("tokyo".equals(place)) return TOKYO_LONGITUDE;
        if ("sf".equals(place)) return SF_LONGITUDE;
        if ("london".equals(place)) return LONDON_LONGITUDE;
        if ("null".equals(place)) return LAB_LONGITUDE;
        return longitude;
    }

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

    /** Host, then charging, unplugged, full, then the host again. */
    public static String nextCharge(String current) {
        if (current == null) return "charging";
        if ("charging".equals(current)) return "unplugged";
        if ("unplugged".equals(current)) return "full";
        return null;
    }

    /** Host, then 5G, LTE, 3G, no service, then the host again. */
    public static String nextRat(String current) {
        if (current == null) return "nr";
        if ("nr".equals(current)) return "lte";
        if ("lte".equals(current)) return "umts";
        if ("umts".equals(current)) return "none";
        return null;
    }

    /** Host, then Null Island, Tokyo, San Francisco, London, then the host again. */
    public static String nextPlace(String current) {
        if (current == null) return "null";
        if ("null".equals(current)) return "tokyo";
        if ("tokyo".equals(current)) return "sf";
        if ("sf".equals(current)) return "london";
        return null;
    }

    public static String placeLabel(String place) {
        if ("null".equals(place)) return "Null Island";
        if ("tokyo".equals(place)) return "Tokyo";
        if ("sf".equals(place)) return "San Francisco";
        if ("london".equals(place)) return "London";
        return "Real phone";
    }

    public static String chargeLabel(String charge) {
        if ("charging".equals(charge)) return "Charging";
        if ("unplugged".equals(charge)) return "Unplugged";
        if ("full".equals(charge)) return "Full";
        return "Real phone";
    }

    public static String ratLabel(String rat) {
        if ("nr".equals(rat)) return "5G";
        if ("lte".equals(rat)) return "LTE";
        if ("umts".equals(rat)) return "3G";
        if ("none".equals(rat)) return "No service";
        return "Real phone";
    }

    public LabOverride withAirplane(Boolean value) {
        return copy(value, bars, battery, charge, rat, latitude, longitude, accuracy, place, walk);
    }

    public LabOverride withBars(Integer value) {
        return copy(airplane, value, battery, charge, rat, latitude, longitude, accuracy, place, walk);
    }

    public LabOverride withBattery(Integer value) {
        return copy(airplane, bars, value, charge, rat, latitude, longitude, accuracy, place, walk);
    }

    public LabOverride withCharge(String value) {
        return copy(airplane, bars, battery, value, rat, latitude, longitude, accuracy, place, walk);
    }

    public LabOverride withRat(String value) {
        return copy(airplane, bars, battery, charge, value, latitude, longitude, accuracy, place, walk);
    }

    public LabOverride withLabFix(boolean on) {
        return on ? withPlace("null") : withPlace(null);
    }

    public LabOverride withPlace(String value) {
        if (value == null) {
            return copy(airplane, bars, battery, charge, rat, null, null, null, null, false);
        }
        double lat, lon;
        if ("null".equals(value)) {
            lat = LAB_LATITUDE;
            lon = LAB_LONGITUDE;
        } else if ("tokyo".equals(value)) {
            lat = TOKYO_LATITUDE;
            lon = TOKYO_LONGITUDE;
        } else if ("sf".equals(value)) {
            lat = SF_LATITUDE;
            lon = SF_LONGITUDE;
        } else if ("london".equals(value)) {
            lat = LONDON_LATITUDE;
            lon = LONDON_LONGITUDE;
        } else {
            throw new IllegalArgumentException("place");
        }
        return copy(airplane, bars, battery, charge, rat, lat, lon, LAB_ACCURACY, value, walk);
    }

    public LabOverride withWalk(boolean on) {
        if (on && latitude == null) {
            LabOverride placed = withPlace("null");
            return placed.copy(placed.airplane, placed.bars, placed.battery, placed.charge, placed.rat,
                    placed.latitude, placed.longitude, placed.accuracy, placed.place, true);
        }
        return copy(airplane, bars, battery, charge, rat, latitude, longitude, accuracy, place, on && latitude != null);
    }

    public LabOverride withFix(double lat, double lon) {
        if (!valid) return this;
        return copy(airplane, bars, battery, charge, rat, lat, lon,
                accuracy == null ? LAB_ACCURACY : accuracy, place, walk);
    }

    public HostFacts apply(HostFacts facts) {
        if (facts == null) throw new IllegalArgumentException("facts");
        if (!engaged()) return facts;
        boolean charging = facts.charging;
        if ("charging".equals(charge) || "full".equals(charge)) charging = true;
        else if ("unplugged".equals(charge)) charging = false;
        boolean data = facts.packetData;
        if ("none".equals(rat) || Boolean.TRUE.equals(airplane)) data = false;
        else if (rat != null) data = true;
        return HostFacts.builder()
                .airplane(airplane != null ? airplane : facts.airplane)
                .signalBars(bars != null ? bars : facts.signalBars)
                .packetData(data)
                .rat(rat != null ? rat : facts.rat)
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
                .charging(charging)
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
        if (rat != null) text.append(" Network ").append(ratLabel(rat)).append('.');
        if (battery != null) text.append(" Battery ").append(battery).append("%.");
        if (charge != null) text.append(" ").append(chargeLabel(charge)).append('.');
        if (latitude != null) {
            text.append(" GPS is ").append(placeLabel(place)).append(", not this phone's position.");
            if (walk) text.append(" Walk on.");
        }
        return text.toString();
    }

    public String render() {
        if (!valid) throw new IllegalStateException("invalid lab file");
        StringBuilder text = new StringBuilder("lab 1\n");
        if (airplane != null) text.append("airplane ").append(airplane ? "1" : "0").append('\n');
        if (bars != null) text.append("bars ").append(bars).append('\n');
        if (battery != null) text.append("battery ").append(battery).append('\n');
        if (charge != null) text.append("charge ").append(charge).append('\n');
        if (rat != null) text.append("rat ").append(rat).append('\n');
        if (place != null) text.append("place ").append(place).append('\n');
        if (latitude != null) {
            text.append(String.format(Locale.US, "fix %.6f %.6f %.1f\n", latitude, longitude, accuracy));
        }
        if (walk) text.append("walk 1\n");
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
            if (Files.size(file) > 2048) return invalid();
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
        String charge = null;
        String rat = null;
        Double latitude = null;
        Double longitude = null;
        Float accuracy = null;
        String place = null;
        boolean walk = false;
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
                case "charge":
                    if (charge != null || parts.length != 2) throw new IllegalArgumentException("charge");
                    if (!"charging".equals(parts[1]) && !"unplugged".equals(parts[1]) && !"full".equals(parts[1]))
                        throw new IllegalArgumentException("charge");
                    charge = parts[1];
                    break;
                case "rat":
                    if (rat != null || parts.length != 2) throw new IllegalArgumentException("rat");
                    if (!"nr".equals(parts[1]) && !"lte".equals(parts[1]) && !"umts".equals(parts[1])
                            && !"none".equals(parts[1]))
                        throw new IllegalArgumentException("rat");
                    rat = parts[1];
                    break;
                case "place":
                    if (place != null || parts.length != 2) throw new IllegalArgumentException("place");
                    if (!"null".equals(parts[1]) && !"tokyo".equals(parts[1]) && !"sf".equals(parts[1])
                            && !"london".equals(parts[1]))
                        throw new IllegalArgumentException("place");
                    place = parts[1];
                    break;
                case "walk":
                    if (walk || parts.length != 2) throw new IllegalArgumentException("walk");
                    if ("1".equals(parts[1])) walk = true;
                    else if ("0".equals(parts[1])) walk = false;
                    else throw new IllegalArgumentException("walk");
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
        if (latitude != null && place == null) {
            if (latitude == LAB_LATITUDE && longitude == LAB_LONGITUDE) place = "null";
        }
        if (walk && latitude == null) walk = false;
        return new LabOverride(true, airplane, bars, battery, charge, rat, latitude, longitude, accuracy, place, walk);
    }

    private LabOverride copy(Boolean airplane, Integer bars, Integer battery, String charge, String rat,
            Double latitude, Double longitude, Float accuracy, String place, boolean walk) {
        return new LabOverride(true, airplane, bars, battery, charge, rat, latitude, longitude, accuracy, place, walk);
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
