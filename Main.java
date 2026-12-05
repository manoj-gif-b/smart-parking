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
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SmartPark v5 — Team Apex (IARE · ACSE01 Java OOP Hackathon)
 * Members: Baipothu Meghanadham, Duvari Prameela, Shivesh Bisht, Arja Nikhil
 *
 * Pure Java OOP Backend + Persistent File Database (Zero external dependencies):
 *   1. SmartParkDatabase : Persistent JSON file database (smartpark_db.json)
 *                          + Persistent audit log (smartpark_audit.log)
 *   2. ParkingSlot       : Encapsulated campus car slot model (C-01 to C-16)
 *   3. ApartmentSlot     : Encapsulated P2P paid apartment slot model
 *   4. ParkingManager    : Business logic, allocation, release, and DB sync
 *   5. Main              : Built-in HttpServer on http://localhost:8080 + Console UI
 *
 * Compile & Run:
 *   javac Main.java
 *   java Main
 */

/* ============================================================
 *  1. SmartParkDatabase — Persistent Disk Storage Engine
 * ============================================================ */
class SmartParkDatabase {
    private final Path dbFile = Paths.get("smartpark_db.json");
    private final Path logFile = Paths.get("smartpark_audit.log");
    private final DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private String lastSavedAt = "Not saved yet";

    public synchronized String loadState() {
        try {
            if (Files.exists(dbFile)) {
                String content = new String(Files.readAllBytes(dbFile), StandardCharsets.UTF_8);
                if (content.trim().startsWith("{")) {
                    lastSavedAt = "Loaded from disk";
                    return content;
                }
            }
        } catch (IOException e) {
            System.out.println("[DB Warning] Could not read " + dbFile + ": " + e.getMessage());
        }
        return null;
    }

    public synchronized void saveState(String json) {
        try {
            Files.write(dbFile, json.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            lastSavedAt = LocalDateTime.now().format(dtf);
        } catch (IOException e) {
            System.out.println("[DB Error] Could not write " + dbFile + ": " + e.getMessage());
        }
    }

    public synchronized void clearState() {
        try {
            Files.deleteIfExists(dbFile);
            lastSavedAt = "Reset at " + LocalDateTime.now().format(dtf);
        } catch (IOException e) {
            System.out.println("[DB Error] Could not reset " + dbFile + ": " + e.getMessage());
        }
    }

    public synchronized void appendAuditLog(String entry) {
        try {
            String line = entry + System.lineSeparator();
            Files.write(logFile, line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {}
    }

    public synchronized long getDbSizeBytes() {
        try { return Files.exists(dbFile) ? Files.size(dbFile) : 0; }
        catch (IOException e) { return 0; }
    }

    public synchronized String getDbFileName() { return dbFile.toAbsolutePath().toString(); }
    public synchronized String getLastSavedAt() { return lastSavedAt; }
}

/* ============================================================
 *  2. ParkingSlot — Encapsulated Campus Car Slot
 * ============================================================ */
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

    @Override
    public String toString() {
        if (!occupied) return String.format("%-5s | %-6s | 4W CAR | AVAILABLE", slotId, rowName);
        return String.format("%-5s | %-6s | 4W CAR | OCCUPIED  | %-12s | %s",
                slotId, rowName, vehicleNumber, timeWindow);
    }
}

/* ============================================================
 *  3. ApartmentSlot — Encapsulated P2P Paid Apartment Slot
 * ============================================================ */
class ApartmentSlot {
    private final String slotId;
    private final String flatNo;
    private final String ownerName;
    private final String vehicleType;
    private boolean sharedByOwner;
    private int hourlyRate;
    private boolean rented;
    private String renterPlate;
    private int ownerEarnings;

    public ApartmentSlot(String slotId, String flatNo, String ownerName, String vehicleType,
                         boolean sharedByOwner, int hourlyRate, int initialEarnings) {
        this.slotId = slotId;
        this.flatNo = flatNo;
        this.ownerName = ownerName;
        this.vehicleType = vehicleType;
        this.sharedByOwner = sharedByOwner;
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

/* ============================================================
 *  4. ParkingManager — Core OOP Manager + Persistent DB Sync
 * ============================================================ */
class ParkingManager {
    private final ArrayList<ParkingSlot> carSlots = new ArrayList<>();
    private final ArrayList<ApartmentSlot> apartmentSlots = new ArrayList<>();
    private final ArrayList<String> activityLog = new ArrayList<>();
    private final DateTimeFormatter tf = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final SmartParkDatabase db = new SmartParkDatabase();
    private String syncedStateJson = null;

    public ParkingManager() {
        initializeSlots();
        this.syncedStateJson = db.loadState();
        if (this.syncedStateJson != null) {
            log("Database restored from smartpark_db.json (" + db.getDbSizeBytes() + " bytes).");
        } else {
            log("Fresh database ready (will persist to smartpark_db.json on first sync).");
        }
    }

    public synchronized void initializeSlots() {
        carSlots.clear();
        apartmentSlots.clear();
        for (int i = 1; i <= 8; i++) carSlots.add(new ParkingSlot(String.format("C-%02d", i), "Row 1"));
        for (int i = 9; i <= 16; i++) carSlots.add(new ParkingSlot(String.format("C-%02d", i), "Row 2"));

        apartmentSlots.add(new ApartmentSlot("APT-01", "A-204", "Aarav Sharma", "4W", true,  30, 420));
        apartmentSlots.add(new ApartmentSlot("APT-02", "A-305", "Priya Reddy",  "4W", true,  25, 300));
        apartmentSlots.add(new ApartmentSlot("APT-03", "B-102", "Rohan Verma",  "2W", false, 15, 135));
        apartmentSlots.add(new ApartmentSlot("APT-04", "B-401", "Sneha Nair",   "4W", true,  35, 280));
        apartmentSlots.add(new ApartmentSlot("APT-05", "C-208", "Karthik Rao",  "4W", false, 40, 240));
        apartmentSlots.add(new ApartmentSlot("APT-06", "C-108", "Ananya Das",   "2W", true,  15, 180));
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
        db.saveState(json);
        if (eventNote != null && !eventNote.isEmpty()) log("DB Sync: " + eventNote);
    }

    public synchronized void resetDatabase() {
        this.syncedStateJson = null;
        db.clearState();
        initializeSlots();
        log("ADMIN RESET: Database cleared and re-initialized.");
    }

    public synchronized void log(String message) {
        String entry = "[" + LocalDateTime.now().format(tf) + "] " + message;
        activityLog.add(0, entry);
        if (activityLog.size() > 100) activityLog.remove(activityLog.size() - 1);
        db.appendAuditLog(entry);
    }

    public synchronized List<String> getActivityLog() { return new ArrayList<>(activityLog); }
    public synchronized SmartParkDatabase getDatabase() { return db; }

    public synchronized void printConsoleSummary() {
        long free = carSlots.stream().filter(s -> !s.isOccupied()).count();
        System.out.println("\n================ IARE CAMPUS CAR SLOTS (" + free + "/" + carSlots.size() + " FREE) ================");
        for (ParkingSlot s : carSlots) System.out.println("  " + s);
        System.out.println("\n================ DATABASE STATUS ================");
        System.out.println("  File: " + db.getDbFileName() + " (" + db.getDbSizeBytes() + " bytes) | Last Saved: " + db.getLastSavedAt());
    }
}

/* ============================================================
 *  5. Main — HttpServer + Admin DB APIs + Console UI
 * ============================================================ */
public class Main {
    private static final int PORT = 8080;
    private static final ParkingManager manager = new ParkingManager();

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);

        server.createContext("/", Main::handleStatic);

        server.createContext("/api/health", ex -> {
            if (handleCors(ex)) return;
            SmartParkDatabase db = manager.getDatabase();
            sendJson(ex, 200, "{\"status\":\"ok\",\"backend\":\"Java OOP + Persistent DB\",\"team\":\"Apex\",\"dbBytes\":" + db.getDbSizeBytes() + ",\"lastSaved\":\"" + esc(db.getLastSavedAt()) + "\"}");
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
                sendJson(ex, 200, "{\"saved\":true,\"dbBytes\":" + manager.getDatabase().getDbSizeBytes() + "}");
            } else {
                sendJson(ex, 405, "{\"error\":\"Method not allowed\"}");
            }
        });

        // Admin Database Info Endpoint
        server.createContext("/api/db/info", ex -> {
            if (handleCors(ex)) return;
            SmartParkDatabase db = manager.getDatabase();
            sendJson(ex, 200, "{\"engine\":\"SmartPark File DB (JSON + Audit Log)\",\"file\":\"smartpark_db.json\",\"bytes\":" + db.getDbSizeBytes() + ",\"lastSaved\":\"" + esc(db.getLastSavedAt()) + "\",\"logCount\":" + manager.getActivityLog().size() + "}");
        });

        // Admin Database Export Endpoint
        server.createContext("/api/db/export", ex -> {
            if (handleCors(ex)) return;
            String state = manager.getSyncedStateJson();
            if (state == null) state = "{\"empty\":true}";
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"smartpark_db_backup.json\"");
            sendJson(ex, 200, state);
        });

        // Admin Database Reset Endpoint
        server.createContext("/api/db/reset", ex -> {
            if (handleCors(ex)) return;
            manager.resetDatabase();
            sendJson(ex, 200, "{\"reset\":true}");
        });

        // Admin Live Server Audit Logs Endpoint
        server.createContext("/api/logs", ex -> {
            if (handleCors(ex)) return;
            StringBuilder sb = new StringBuilder("[");
            List<String> logs = manager.getActivityLog();
            for (int i = 0; i < logs.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append("\"").append(esc(logs.get(i))).append("\"");
            }
            sb.append("]");
            sendJson(ex, 200, sb.toString());
        });

        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("==========================================================");
        System.out.println("  SmartPark v5 — Team Apex (Admin Panel + Persistent DB)");
        System.out.println("  Web App  : http://localhost:" + PORT);
        System.out.println("  Database : smartpark_db.json (auto-persisted on disk)");
        System.out.println("==========================================================");

        runConsoleMenu(server);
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

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void runConsoleMenu(HttpServer server) {
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.println("\n[Console Menu] 1. Status & DB  2. Allocate Car  3. Release Car  4. Audit Logs  0. Exit");
            System.out.print("Choice > ");
            if (!sc.hasNextLine()) break;
            String ch = sc.nextLine().trim();
            try {
                switch (ch) {
                    case "1": manager.printConsoleSummary(); break;
                    case "2":
                        System.out.print("Car Plate: ");
                        System.out.println("-> Allocated: " + manager.allocateCar(sc.nextLine().trim(), "Console"));
                        break;
                    case "3":
                        System.out.print("Car Slot ID (e.g. C-01): ");
                        System.out.println("-> Released: " + manager.releaseCar(sc.nextLine().trim()));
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
