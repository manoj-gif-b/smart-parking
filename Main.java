import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SmartPark v4 — Team Apex (IARE · ACSE01 Java OOP Hackathon)
 * Members: Baipothu Meghanadham, Duvari Prameela, Shivesh Bisht, Arja Nikhil
 *
 * Campus Layout:
 *   - Open Bike Zone (North): Free/random parking for two-wheelers (no slot booking required)
 *   - Car Row 1 (C-01 to C-08) & Car Row 2 (C-09 to C-16): Managed 4W car slots
 *   - Apartment P2P Paid-Slot Exchange: APT-01 to APT-06
 *
 * Compile & Run:
 *   javac Main.java
 *   java Main
 */

class ParkingSlot {
    private final String slotId;
    private final String rowName;
    private boolean occupied;
    private String vehicleNumber;
    private String timeWindow;

    public ParkingSlot(String slotId, String rowName) {
        this.slotId = slotId;
        this.rowName = rowName;
        this.occupied = false;
        this.vehicleNumber = "";
        this.timeWindow = "";
    }

    public void allocateSlot(String vehicleNumber, String timeWindow) {
        if (this.occupied) throw new IllegalStateException("Car slot " + slotId + " is already occupied.");
        this.vehicleNumber = vehicleNumber;
        this.timeWindow = (timeWindow == null || timeWindow.isEmpty()) ? "Active Window" : timeWindow;
        this.occupied = true;
    }

    public String releaseSlot() {
        if (!this.occupied) throw new IllegalStateException("Car slot " + slotId + " is already available.");
        String prev = this.vehicleNumber;
        this.vehicleNumber = "";
        this.timeWindow = "";
        this.occupied = false;
        return prev;
    }

    public String getSlotId()        { return slotId; }
    public String getRowName()       { return rowName; }
    public boolean isOccupied()      { return occupied; }
    public String getVehicleNumber() { return vehicleNumber; }
    public String getTimeWindow()    { return timeWindow; }

    @Override
    public String toString() {
        if (!occupied) return String.format("%-5s | %-6s | 4W CAR | AVAILABLE", slotId, rowName);
        return String.format("%-5s | %-6s | 4W CAR | OCCUPIED  | %-12s | %s",
                slotId, rowName, vehicleNumber, timeWindow);
    }
}

class ApartmentSlot {
    private final String slotId;
    private final String flatNo;
    private final String ownerName;
    private final String vehicleType;
    private boolean sharedByOwner;
    private String availableWindow;
    private int hourlyRate;
    private boolean rented;
    private String renterPlate;
    private int ownerEarnings;

    public ApartmentSlot(String slotId, String flatNo, String ownerName, String vehicleType,
                         boolean sharedByOwner, String availableWindow, int hourlyRate, int initialEarnings) {
        this.slotId = slotId;
        this.flatNo = flatNo;
        this.ownerName = ownerName;
        this.vehicleType = vehicleType;
        this.sharedByOwner = sharedByOwner;
        this.availableWindow = availableWindow;
        this.hourlyRate = hourlyRate;
        this.rented = false;
        this.renterPlate = "";
        this.ownerEarnings = initialEarnings;
    }

    @Override
    public String toString() {
        String st = rented ? ("RENTED (" + renterPlate + ")") : (sharedByOwner ? "SHARED (FREE)" : "OWNER USE");
        return String.format("%-6s | Flat %-5s | %-14s | %-18s | Rs.%d/hr | Earned: Rs.%d",
                slotId, flatNo, ownerName, st, hourlyRate, ownerEarnings);
    }
}

class ParkingManager {
    private final ArrayList<ParkingSlot> carSlots = new ArrayList<>();
    private final ArrayList<ApartmentSlot> apartmentSlots = new ArrayList<>();
    private final ArrayList<String> activityLog = new ArrayList<>();
    private final DateTimeFormatter tf = DateTimeFormatter.ofPattern("HH:mm:ss");
    private String syncedStateJson = null;

    public ParkingManager() { initializeSlots(); }

    public synchronized void initializeSlots() {
        carSlots.clear();
        apartmentSlots.clear();
        for (int i = 1; i <= 8; i++) carSlots.add(new ParkingSlot(String.format("C-%02d", i), "Row 1"));
        for (int i = 9; i <= 16; i++) carSlots.add(new ParkingSlot(String.format("C-%02d", i), "Row 2"));

        apartmentSlots.add(new ApartmentSlot("APT-01", "A-204", "Aarav Sharma", "4W", true,  "09:00 AM - 06:00 PM", 30, 420));
        apartmentSlots.add(new ApartmentSlot("APT-02", "A-305", "Priya Reddy",  "4W", true,  "10:00 AM - 05:00 PM", 25, 300));
        apartmentSlots.add(new ApartmentSlot("APT-03", "B-102", "Rohan Verma",  "2W", false, "09:00 AM - 06:00 PM", 15, 135));
        apartmentSlots.add(new ApartmentSlot("APT-04", "B-401", "Sneha Nair",   "4W", true,  "08:30 AM - 04:30 PM", 35, 280));
        apartmentSlots.add(new ApartmentSlot("APT-05", "C-208", "Karthik Rao",  "4W", false, "06:00 PM - 11:00 PM", 40, 240));
        apartmentSlots.add(new ApartmentSlot("APT-06", "C-108", "Ananya Das",   "2W", true,  "09:00 AM - 07:00 PM", 15, 180));
        log("Initialized 16 IARE Campus Car Slots (Row 1 & Row 2) + Open Bike Zone + 6 Apartment P2P Slots.");
    }

    public synchronized String allocateCar(String plate, String window) {
        if (plate == null || plate.trim().length() < 4) throw new IllegalArgumentException("Invalid vehicle plate.");
        String norm = plate.trim().toUpperCase();
        for (ParkingSlot s : carSlots) {
            if (s.isOccupied() && s.getVehicleNumber().equalsIgnoreCase(norm))
                throw new IllegalArgumentException("Car " + norm + " is already parked in " + s.getSlotId());
        }
        for (ParkingSlot s : carSlots) {
            if (!s.isOccupied()) {
                s.allocateSlot(norm, window);
                log("Campus CAR ALLOCATED " + s.getSlotId() + " -> " + norm);
                return s.getSlotId();
            }
        }
        throw new IllegalStateException("Campus Car Parking Full!");
    }

    public synchronized String releaseCar(String slotId) {
        for (ParkingSlot s : carSlots) {
            if (s.getSlotId().equalsIgnoreCase(slotId)) {
                String plate = s.releaseSlot();
                log("Campus CAR RELEASED " + s.getSlotId() + " (was " + plate + ")");
                return plate;
            }
        }
        throw new IllegalArgumentException("Invalid car slot ID: " + slotId);
    }

    public synchronized String getSyncedStateJson() { return syncedStateJson; }
    public synchronized void setSyncedStateJson(String json, String eventNote) {
        this.syncedStateJson = json;
        if (eventNote != null && !eventNote.isEmpty()) log("Web Sync: " + eventNote);
    }

    public synchronized void log(String message) {
        activityLog.add(0, "[" + LocalTime.now().format(tf) + "] " + message);
        if (activityLog.size() > 60) activityLog.remove(activityLog.size() - 1);
    }

    public synchronized List<String> getActivityLog() { return new ArrayList<>(activityLog); }

    public synchronized void printConsoleSummary() {
        long free = carSlots.stream().filter(s -> !s.isOccupied()).count();
        System.out.println("\n================ IARE CAMPUS CAR SLOTS (" + free + "/" + carSlots.size() + " FREE) ================");
        System.out.println("  [North Zone] Bikes: OPEN / RANDOM PARKING (No slot booking required)");
        for (ParkingSlot s : carSlots) System.out.println("  " + s);
        System.out.println("\n================ APARTMENT P2P PAID SLOTS ================");
        for (ApartmentSlot a : apartmentSlots) System.out.println("  " + a);
    }
}

public class Main {
    private static final int PORT = 8080;
    private static final ParkingManager manager = new ParkingManager();

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);

        server.createContext("/", Main::handleStatic);

        server.createContext("/api/health", ex -> {
            if (handleCors(ex)) return;
            sendJson(ex, 200, "{\"status\":\"ok\",\"backend\":\"Java OOP HttpServer\",\"team\":\"Apex\",\"appleMapsConfigured\":" + isAppleMapsConfigured() + "}");
        });

        server.createContext("/api/apple-maps/token", ex -> {
            if (handleCors(ex)) return;
            String token = System.getenv("APPLE_MAPS_TOKEN");
            if (token != null && !token.trim().isEmpty()) {
                sendJson(ex, 200, "{\"configured\":true,\"token\":\"" + esc(token.trim()) + "\"}");
            } else {
                sendJson(ex, 200, "{\"configured\":false,\"reason\":\"APPLE_MAPS_TOKEN environment variable is not set.\"}");
            }
        });

        server.createContext("/api/state", ex -> {
            if (handleCors(ex)) return;
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                String state = manager.getSyncedStateJson();
                sendJson(ex, 200, state == null ? "{\"empty\":true}" : state);
            } else if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
                String body = readBody(ex);
                String note = ex.getRequestHeaders().getFirst("X-SmartPark-Event");
                manager.setSyncedStateJson(body, note);
                sendJson(ex, 200, "{\"saved\":true}");
            } else {
                sendJson(ex, 405, "{\"error\":\"Method not allowed\"}");
            }
        });

        server.createContext("/api/campus/allocate", ex -> {
            if (handleCors(ex)) return;
            try {
                String body = readBody(ex);
                String slotId = manager.allocateCar(
                        extractJson(body, "plate", ""),
                        extractJson(body, "timeWindow", "Active Window"));
                sendJson(ex, 200, "{\"ok\":true,\"slotId\":\"" + slotId + "\"}");
            } catch (Exception e) {
                sendJson(ex, 400, "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}");
            }
        });

        server.createContext("/api/campus/release", ex -> {
            if (handleCors(ex)) return;
            try {
                String body = readBody(ex);
                String plate = manager.releaseCar(extractJson(body, "slotId", ""));
                sendJson(ex, 200, "{\"ok\":true,\"releasedPlate\":\"" + esc(plate) + "\"}");
            } catch (Exception e) {
                sendJson(ex, 400, "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}");
            }
        });

        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("==========================================================");
        System.out.println("  SmartPark v4 — Team Apex (IARE Campus Car-Only Slots)");
        System.out.println("  Web App         : http://localhost:" + PORT);
        System.out.println("  Apple MapKit JS : " + (isAppleMapsConfigured() ? "CONFIGURED" : "DEMO FALLBACK"));
        System.out.println("==========================================================");

        runConsoleMenu(server);
    }

    private static boolean isAppleMapsConfigured() {
        String t = System.getenv("APPLE_MAPS_TOKEN");
        return t != null && !t.trim().isEmpty();
    }

    private static void handleStatic(HttpExchange ex) throws IOException {
        if (handleCors(ex)) return;
        Path htmlPath = Paths.get("index.html");
        if (!Files.exists(htmlPath)) {
            sendText(ex, 404, "index.html not found.");
            return;
        }
        byte[] bytes = Files.readAllBytes(htmlPath);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static boolean handleCors(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, X-SmartPark-Event");
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            return true;
        }
        return false;
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    private static void sendText(HttpExchange ex, int status, String txt) throws IOException {
        byte[] b = txt.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    private static String extractJson(String json, String key, String fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : fallback;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void runConsoleMenu(HttpServer server) {
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.println("\n[Console Menu] 1. Status  2. Allocate Car Slot  3. Release Car Slot  4. Logs  0. Exit");
            System.out.print("Choice > ");
            if (!sc.hasNextLine()) break;
            String ch = sc.nextLine().trim();
            try {
                switch (ch) {
                    case "1": manager.printConsoleSummary(); break;
                    case "2":
                        System.out.print("Car Plate (e.g. TS09AB1234): ");
                        System.out.println("-> Allocated Car Slot: " + manager.allocateCar(sc.nextLine().trim(), "Console Entry"));
                        break;
                    case "3":
                        System.out.print("Car Slot ID (e.g. C-01): ");
                        System.out.println("-> Released car: " + manager.releaseCar(sc.nextLine().trim()));
                        break;
                    case "4":
                        for (String l : manager.getActivityLog()) System.out.println("  " + l);
                        break;
                    case "0": server.stop(0); return;
                    default: System.out.println("Invalid option.");
                }
            } catch (Exception e) { System.out.println("Error: " + e.getMessage()); }
        }
    }
}
