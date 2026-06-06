package com.example.wifimap;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    // UI Elements
    private MapView mapView;
    private TextView tvCoordinates;
    private TextView tvLocation;
    private TextView tvStats;
    private Button btnScanWifi;
    private Button btnFindNearbyWifi;
    private Button btnShowWifiMap;

    // Location & Map
    private MyLocationNewOverlay locationOverlay;
    private WifiManager wifiManager;
    private SharedPreferences sharedPreferences;
    private Gson gson = new Gson();
    private Handler handler = new Handler(Looper.getMainLooper());

    // Scanning state
    private boolean isScanning = false;
    private long lastScanTime = 0;
    private final int MIN_SCAN_INTERVAL = 5000;
    private final int SCAN_TIMEOUT = 10000;
    private final int SCAN_RADIUS = 200;

    // Tracking state
    private boolean isTracking = false;
    private double totalDistance = 0;
    private Location lastTrackPoint = null;
    private List<GeoPoint> trackPoints = new ArrayList<>();
    private Polyline trackPolyline = null;

    // Counters
    private int wifiSpotsCount = 0;

    // Data class for saved WiFi networks
    private static class SavedWifiNetwork {
        String ssid;
        String bssid;
        double latitude;
        double longitude;
        int signalStrength;
        String capabilities;
        long lastSeen;

        SavedWifiNetwork(String ssid, String bssid, double latitude, double longitude,
                         int signalStrength, String capabilities, long lastSeen) {
            this.ssid = ssid;
            this.bssid = bssid;
            this.latitude = latitude;
            this.longitude = longitude;
            this.signalStrength = signalStrength;
            this.capabilities = capabilities;
            this.lastSeen = lastSeen;
        }
    }

    // Class for Ufa Wi-Fi spots
    private static class UfaWifiSpot {
        String name;
        double latitude;
        double longitude;
        String address;
        String category;
        String provider;
        String note;

        UfaWifiSpot(String name, double latitude, double longitude, String address,
                    String category, String provider, String note) {
            this.name = name;
            this.latitude = latitude;
            this.longitude = longitude;
            this.address = address;
            this.category = category;
            this.provider = provider;
            this.note = note;
        }
    }

    private static final String PREFS_NAME = "WifiMapPrefs";
    private static final String OPEN_NETWORKS_KEY = "open_networks";
    private static final int PERMISSION_REQUEST_CODE = 100;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Configuration.getInstance().load(getApplicationContext(),
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(getApplicationContext()));

        setContentView(R.layout.activity_main);

        initViews();
        setupMap();
        loadUfaWifiSpots();
        requestPermissions();
        setupButtons();

        wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        sharedPreferences = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        checkWifiStatus();
        loadSavedOpenNetworks();

        tvStats.setText("📊 Wi-Fi точек на карте: " + wifiSpotsCount);
    }

    private void initViews() {
        mapView = findViewById(R.id.mapView);
        tvCoordinates = findViewById(R.id.tvCoordinates);
        tvLocation = findViewById(R.id.tvLocation);
        tvStats = findViewById(R.id.tvStats);
        btnScanWifi = findViewById(R.id.btnScanWifi);
        btnFindNearbyWifi = findViewById(R.id.btnFindNearbyWifi);
        btnShowWifiMap = findViewById(R.id.btnShowWifiMap);
    }

    private void setupMap() {
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.getController().setZoom(12.0);
        // Центрируем на Уфе
        mapView.getController().setCenter(new GeoPoint(54.7355, 55.9580));

        tvCoordinates.setText("📍 Уфа, Россия");
        tvLocation.setText("📍 Республика Башкортостан");
    }

    private void loadUfaWifiSpots() {
        List<UfaWifiSpot> ufaWifiSpots = new ArrayList<>();

        // ========== ТОРГОВЫЕ ЦЕНТРЫ ==========
        ufaWifiSpots.add(new UfaWifiSpot("ТРЦ МЕГА", 54.7412, 55.9760, "просп. Октября, 4/1", "Торговый центр", "Mega", "Бесплатный Wi-Fi на всей территории"));
        ufaWifiSpots.add(new UfaWifiSpot("ТРЦ ПЛАНЕТА", 54.7342, 55.9705, "ул. Менделеева, 137", "Торговый центр", "Planeta", "Бесплатный Wi-Fi в ТРЦ"));
        ufaWifiSpots.add(new UfaWifiSpot("АЗИЯ МОЛЛ", 54.7295, 55.9680, "ул. Менделеева, 134", "Торговый центр", "Asia Mall", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("МИР ПЛАЗА", 54.7280, 55.9550, "ул. Коммунистическая, 71", "Торговый центр", "Mir Plaza", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("ГАЛЕРЕЯ ART", 54.7255, 55.9620, "ул. Кирова, 41", "Торговый центр", "Gallery", "Бесплатный Wi-Fi"));

        // ========== КАФЕ И РЕСТОРАНЫ ==========
        ufaWifiSpots.add(new UfaWifiSpot("McDonald's Ленина", 54.7295, 55.9580, "ул. Ленина, 56", "Кафе", "McDonald's", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("McDonald's Октября", 54.7320, 55.9750, "просп. Октября, 56", "Кафе", "McDonald's", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("KFC МЕГА", 54.7380, 55.9820, "просп. Октября, 4/1", "Кафе", "KFC", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("KFC Кирова", 54.7220, 55.9450, "ул. Кирова, 45", "Кафе", "KFC", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Burger King", 54.7345, 55.9650, "ул. Менделеева, 137", "Кафе", "Burger King", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Coffee Love Центр", 54.7350, 55.9585, "ул. Ленина, 54", "Кофейня", "Coffee Love", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Coffee Love Октября", 54.7285, 55.9520, "просп. Октября, 41", "Кофейня", "Coffee Love", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Coffee Bean", 54.7315, 55.9630, "ул. Ленина, 78", "Кофейня", "Coffee Bean", "Wi-Fi для посетителей"));
        ufaWifiSpots.add(new UfaWifiSpot("Subway", 54.7335, 55.9600, "ул. Ленина, 50", "Кафе", "Subway", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Dodo Pizza", 54.7305, 55.9650, "ул. Менделеева, 128", "Пиццерия", "Dodo Pizza", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Papa John's", 54.7360, 55.9620, "ул. Ленина, 67", "Пиццерия", "Papa John's", "Wi-Fi для гостей"));

        // ========== ОБЩЕСТВЕННЫЕ МЕСТА ==========
        ufaWifiSpots.add(new UfaWifiSpot("Аэропорт Уфа", 54.5575, 55.8740, "Аэропорт, 1", "Транспорт", "Airport", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Ж/Д Вокзал", 54.7220, 55.9420, "ул. Вокзальная, 1", "Транспорт", "RZD", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Автовокзал Южный", 54.7180, 55.9380, "ул. Рихарда Зорге, 2", "Транспорт", "BashAvto", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Конгресс-холл Торатау", 54.7185, 55.9248, "ул. Заки Валиди, 3", "Культура", "Congress", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Уфа-Арена", 54.7345, 55.9780, "ул. Ленина, 89", "Спорт", "Arena", "Wi-Fi на стадионе"));

        // ========== ПАРКИ ==========
        ufaWifiSpots.add(new UfaWifiSpot("Центральный парк", 54.7280, 55.9500, "ул. Ленина, 65", "Парк", "City", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Парк Победы", 54.7145, 55.9505, "ул. Комарова, 7", "Парк", "City", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Парк Якутова", 54.7405, 55.9420, "ул. Коммунистическая", "Парк", "City", "Бесплатный Wi-Fi"));

        // ========== УЧЕБНЫЕ ЗАВЕДЕНИЯ ==========
        ufaWifiSpots.add(new UfaWifiSpot("БашГУ", 54.7185, 55.9635, "ул. Заки Валиди, 32", "ВУЗ", "BashSU", "Eduroam и гостевой Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("УГАТУ", 54.7250, 55.9320, "ул. Карла Маркса, 12", "ВУЗ", "USATU", "Гостевой Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("БГМУ", 54.7405, 55.9680, "ул. Ленина, 3", "ВУЗ", "BashMed", "Гостевой Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Национальная библиотека", 54.7260, 55.9480, "ул. Ленина, 4", "Библиотека", "Library", "Бесплатный Wi-Fi"));

        // ========== КУЛЬТУРА ==========
        ufaWifiSpots.add(new UfaWifiSpot("Театр оперы и балета", 54.7227, 55.9470, "ул. Ленина, 5", "Театр", "Culture", "Wi-Fi в фойе"));
        ufaWifiSpots.add(new UfaWifiSpot("Башкирская филармония", 54.7210, 55.9440, "ул. Ленина, 50", "Культура", "Culture", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Национальный музей", 54.7240, 55.9560, "ул. Советская, 14", "Музей", "Museum", "Wi-Fi в музее"));

        // ========== ГОСТИНИЦЫ ==========
        ufaWifiSpots.add(new UfaWifiSpot("Hilton Garden Inn", 54.7340, 55.9600, "ул. Ленина, 67", "Гостиница", "Hilton", "Wi-Fi для гостей"));
        ufaWifiSpots.add(new UfaWifiSpot("Holiday Inn", 54.7380, 55.9740, "просп. Октября, 4/2", "Гостиница", "Holiday Inn", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("President Hotel", 54.7265, 55.9430, "ул. Авроры, 2", "Гостиница", "President", "Wi-Fi в номерах"));

        // ========== БИЗНЕС-ЦЕНТРЫ ==========
        ufaWifiSpots.add(new UfaWifiSpot("Бизнес-парк", 54.7320, 55.9690, "ул. Менделеева, 130", "Бизнес", "Business", "Гостевой Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("Деловой центр", 54.7355, 55.9580, "ул. Ленина, 60", "Бизнес", "City", "Бесплатный Wi-Fi"));

        // ========== ДОПОЛНИТЕЛЬНЫЕ ТОЧКИ ==========
        ufaWifiSpots.add(new UfaWifiSpot("Семейный парк", 54.7205, 55.9700, "ул. Менделеева, 140", "Развлечения", "Family Park", "Wi-Fi в детском центре"));
        ufaWifiSpots.add(new UfaWifiSpot("Стадион Нефтяник", 54.7280, 55.9360, "ул. Кирова, 42", "Спорт", "Stadium", "Бесплатный Wi-Fi"));
        ufaWifiSpots.add(new UfaWifiSpot("ТЦ Башкортостан", 54.7265, 55.9525, "ул. Ленина, 55", "Торговля", "Bashkortostan", "Бесплатный Wi-Fi"));

        // Добавляем маркеры на карту
        for (UfaWifiSpot spot : ufaWifiSpots) {
            addUfaWifiSpotMarker(spot);
            wifiSpotsCount++;
        }
    }

    private void addUfaWifiSpotMarker(UfaWifiSpot spot) {
        Marker marker = new Marker(mapView);
        marker.setPosition(new GeoPoint(spot.latitude, spot.longitude));
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);

        // Выбор иконки в зависимости от категории
        if (spot.category.contains("Торговый центр") || spot.category.contains("Торговля")) {
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_edit));
        } else if (spot.category.contains("Кафе") || spot.category.contains("Кофейня") || spot.category.contains("Пиццерия")) {
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_agenda));
        } else if (spot.category.contains("Транспорт")) {
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_compass));
        } else if (spot.category.contains("Парк")) {
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_gallery));
        } else if (spot.category.contains("ВУЗ") || spot.category.contains("Библиотека")) {
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_manage));
        } else {
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_mylocation));
        }

        marker.setTitle("🔓 " + spot.name);

        String categoryIcon;
        switch (spot.category) {
            case "Торговый центр": categoryIcon = "🏬"; break;
            case "Кафе": categoryIcon = "☕"; break;
            case "Кофейня": categoryIcon = "☕"; break;
            case "Пиццерия": categoryIcon = "🍕"; break;
            case "Транспорт": categoryIcon = "🚆"; break;
            case "Парк": categoryIcon = "🌳"; break;
            case "ВУЗ": categoryIcon = "🎓"; break;
            case "Библиотека": categoryIcon = "📚"; break;
            case "Театр": categoryIcon = "🎭"; break;
            case "Музей": categoryIcon = "🏛️"; break;
            case "Гостиница": categoryIcon = "🏨"; break;
            case "Бизнес": categoryIcon = "💼"; break;
            default: categoryIcon = "📍";
        }

        marker.setSnippet(categoryIcon + " " + spot.category +
                "\n📍 " + spot.address +
                "\n📶 " + spot.provider +
                "\n🔓 Бесплатный открытый Wi-Fi" +
                "\n💬 " + spot.note +
                "\n\n📱 Как подключиться:\n1. Включите Wi-Fi\n2. Найдите сеть в списке\n3. Подключитесь автоматически");

        marker.setOnMarkerClickListener((marker1, mapView1) -> {
            marker1.showInfoWindow();
            mapView1.getController().animateTo(new GeoPoint(spot.latitude, spot.longitude));

            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("🔓 " + spot.name);
            builder.setMessage(categoryIcon + " " + spot.category +
                    "\n\n📍 Адрес: " + spot.address +
                    "\n📶 Провайдер: " + spot.provider +
                    "\n🔓 Тип: Бесплатная открытая сеть" +
                    "\n💬 " + spot.note +
                    "\n\n📱 Инструкция по подключению:\n" +
                    "1️⃣ Включите Wi-Fi на телефоне\n" +
                    "2️⃣ Найдите сеть \"" + spot.name + "\" в списке\n" +
                    "3️⃣ Нажмите \"Подключиться\"\n" +
                    "4️⃣ Наслаждайтесь бесплатным интернетом!");
            builder.setPositiveButton("Понятно", null);
            builder.setNeutralButton("Построить маршрут", (dialog, which) -> {
                // Открываем карты с маршрутом
                String uri = "geo:" + spot.latitude + "," + spot.longitude + "?q=" + spot.latitude + "," + spot.longitude;
                Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri));
                startActivity(intent);
            });
            builder.show();
            return true;
        });

        mapView.getOverlays().add(marker);
    }

    private void setupButtons() {
        btnScanWifi.setOnClickListener(v -> {
            if (!isScanning) {
                scanWifiNetworks(false);
            } else {
                Toast.makeText(this, "⏳ Сканирование выполняется...", Toast.LENGTH_SHORT).show();
            }
        });

        btnFindNearbyWifi.setOnClickListener(v -> {
            if (!isScanning) {
                scanWifiNetworks(true);
            } else {
                Toast.makeText(this, "⏳ Сканирование выполняется...", Toast.LENGTH_SHORT).show();
            }
        });

        btnShowWifiMap.setOnClickListener(v -> {
            showWifiMapInfo();
        });
    }

    private void showWifiMapInfo() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("🗺️ Карта Wi-Fi точек Уфы");
        builder.setMessage("📡 На карте отмечено " + wifiSpotsCount + " открытых Wi-Fi точек!\n\n" +
                "📍 Где искать бесплатный Wi-Fi:\n" +
                "• 🏬 ТРЦ: МЕГА, Планета, Азия Молл\n" +
                "• ☕ Кафе: McDonald's, KFC, Coffee Love\n" +
                "• 🚆 Транспорт: Аэропорт, вокзалы\n" +
                "• 🌳 Парки: Центральный, Победы\n" +
                "• 🎓 ВУЗы: БашГУ, УГАТУ, БГМУ\n" +
                "• 🏛️ Культура: Театры, музеи, библиотеки\n" +
                "• 🏨 Гостиницы и бизнес-центры\n\n" +
                "💡 Чтобы увидеть сеть:\n" +
                "1. Включите Wi-Fi на телефоне\n" +
                "2. Подойдите к отмеченному месту\n" +
                "3. Найдите сеть в списке Wi-Fi\n" +
                "4. Подключитесь автоматически\n\n" +
                "📱 Нажмите на любой маркер для подробной информации!");
        builder.setPositiveButton("Понятно", null);
        builder.show();
    }

    private void checkWifiStatus() {
        if (wifiManager != null && !wifiManager.isWifiEnabled()) {
            Toast.makeText(this, "⚠️ Wi-Fi выключен. Включите Wi-Fi для сканирования реальных сетей", Toast.LENGTH_LONG).show();
        }
    }

    private void requestPermissions() {
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        permissions.add(Manifest.permission.ACCESS_WIFI_STATE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        }

        List<String> permissionsToRequest = new ArrayList<>();
        for (String perm : permissions) {
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(perm);
            }
        }

        if (!permissionsToRequest.isEmpty()) {
            ActivityCompat.requestPermissions(this, permissionsToRequest.toArray(new String[0]), PERMISSION_REQUEST_CODE);
        } else {
            setupLocationOverlay();
        }
    }

    private void setupLocationOverlay() {
        GpsMyLocationProvider myLocationProvider = new GpsMyLocationProvider(this);
        myLocationProvider.setLocationUpdateMinDistance(5);
        myLocationProvider.setLocationUpdateMinTime(2000);

        locationOverlay = new MyLocationNewOverlay(myLocationProvider, mapView);
        locationOverlay.enableMyLocation();
        locationOverlay.enableFollowLocation();
        mapView.getOverlays().add(locationOverlay);

        locationOverlay.runOnFirstFix(() -> runOnUiThread(() -> {
            Location lastFix = locationOverlay.getLastFix();
            if (lastFix != null) {
                updateLocationInfo(lastFix);
                Toast.makeText(this, "✅ GPS готов", Toast.LENGTH_SHORT).show();
            }
        }));

        startLocationUpdates();
    }

    private void startLocationUpdates() {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                Location lastFix = locationOverlay.getLastFix();
                if (lastFix != null) {
                    updateLocationInfo(lastFix);
                }
                handler.postDelayed(this, 2000);
            }
        }, 2000);
    }

    private void updateLocationInfo(Location location) {
        tvCoordinates.setText(String.format("📍 Координаты: %.6f, %.6f", location.getLatitude(), location.getLongitude()));
        getAddressFromLocation(location.getLatitude(), location.getLongitude(), address ->
                runOnUiThread(() -> tvLocation.setText("📍 " + address)));
    }

    private void getAddressFromLocation(double lat, double lon, AddressCallback callback) {
        new Thread(() -> {
            try {
                Geocoder geocoder = new Geocoder(this, new Locale("ru"));
                List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);
                String addressText = "Уфа, Россия";
                if (addresses != null && !addresses.isEmpty()) {
                    String city = addresses.get(0).getLocality();
                    if (city != null && !city.isEmpty()) {
                        addressText = city;
                    }
                }
                callback.onAddress(addressText);
            } catch (IOException e) {
                e.printStackTrace();
                callback.onAddress("Уфа, Россия");
            }
        }).start();
    }

    interface AddressCallback {
        void onAddress(String address);
    }

    private void scanWifiNetworks(boolean showOnlyOpen) {
        if (wifiManager == null || !wifiManager.isWifiEnabled()) {
            Toast.makeText(this, "⚠️ Включите Wi-Fi для сканирования реальных сетей", Toast.LENGTH_LONG).show();
            return;
        }

        long currentTime = System.currentTimeMillis();
        if (currentTime - lastScanTime < MIN_SCAN_INTERVAL && lastScanTime > 0) {
            Toast.makeText(this, "⏳ Подождите", Toast.LENGTH_SHORT).show();
            return;
        }

        isScanning = true;
        lastScanTime = currentTime;
        Toast.makeText(this, showOnlyOpen ? "🔍 Поиск открытых сетей..." : "🔍 Сканирование...", Toast.LENGTH_SHORT).show();

        BroadcastReceiver scanReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent.getAction().equals(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)) {
                    boolean success = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false);
                    if (success) {
                        try {
                            List<ScanResult> scanResults = wifiManager.getScanResults();
                            runOnUiThread(() -> processScanResults(scanResults, showOnlyOpen));
                        } catch (SecurityException e) {
                            runOnUiThread(() -> Toast.makeText(MainActivity.this, "❌ Ошибка доступа", Toast.LENGTH_LONG).show());
                        }
                    }
                    isScanning = false;
                    try {
                        unregisterReceiver(this);
                    } catch (IllegalArgumentException e) {
                        // Already unregistered
                    }
                }
            }
        };

        registerReceiver(scanReceiver, new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
        wifiManager.startScan();

        handler.postDelayed(() -> {
            if (isScanning) {
                isScanning = false;
                try {
                    unregisterReceiver(scanReceiver);
                } catch (Exception e) {
                    // Ignore
                }
                Toast.makeText(this, "⏱️ Таймаут", Toast.LENGTH_SHORT).show();
            }
        }, SCAN_TIMEOUT);
    }

    private void processScanResults(List<ScanResult> scanResults, boolean showOnlyOpen) {
        // Очищаем только маркеры реальных сетей, оставляя карту Wi-Fi точек Уфы
        clearRealWifiMarkers();

        Location currentLocation = locationOverlay.getLastFix();

        if (currentLocation == null) {
            Toast.makeText(this, "⚠️ Геолокация не определена. Показаны только карта Wi-Fi точек Уфы", Toast.LENGTH_LONG).show();
            return;
        }

        double baseLat = currentLocation.getLatitude();
        double baseLon = currentLocation.getLongitude();

        List<ScanResult> visibleNetworks = new ArrayList<>();
        for (ScanResult result : scanResults) {
            if (result.SSID != null && !result.SSID.isEmpty()) {
                visibleNetworks.add(result);
            }
        }

        if (visibleNetworks.isEmpty()) {
            Toast.makeText(this, "📡 Реальных сетей не найдено. Показаны только карта Wi-Fi точек Уфы", Toast.LENGTH_SHORT).show();
            return;
        }

        List<ScanResult> openNetworks = new ArrayList<>();
        for (ScanResult network : visibleNetworks) {
            if (isNetworkOpen(network.capabilities)) {
                openNetworks.add(network);
            }
        }

        // Сохраняем открытые сети
        List<SavedWifiNetwork> savedOpenNetworks = new ArrayList<>();
        for (ScanResult network : openNetworks) {
            savedOpenNetworks.add(new SavedWifiNetwork(
                    network.SSID, network.BSSID,
                    baseLat, baseLon,
                    network.level, network.capabilities, System.currentTimeMillis()));
        }
        updateSavedNetworks(savedOpenNetworks);

        // Отображаем реальные сети
        if (showOnlyOpen) {
            for (int i = 0; i < openNetworks.size(); i++) {
                ScanResult network = openNetworks.get(i);
                double angle = i * (360.0 / Math.max(openNetworks.size(), 1));
                double distance = SCAN_RADIUS / 111111.0;
                double lat = baseLat + distance * Math.cos(Math.toRadians(angle));
                double lon = baseLon + distance * Math.sin(Math.toRadians(angle));

                addRealWifiMarker(new GeoPoint(lat, lon), network.SSID, network.level, true);
            }
            Toast.makeText(this, "🔓 Найдено открытых сетей: " + openNetworks.size() + "\n🗺️ На карте " + wifiSpotsCount + " точек Уфы", Toast.LENGTH_LONG).show();
        } else {
            for (int i = 0; i < visibleNetworks.size(); i++) {
                ScanResult network = visibleNetworks.get(i);
                double angle = i * (360.0 / visibleNetworks.size());
                double distance = SCAN_RADIUS / 111111.0;
                double lat = baseLat + distance * Math.cos(Math.toRadians(angle));
                double lon = baseLon + distance * Math.sin(Math.toRadians(angle));

                addRealWifiMarker(new GeoPoint(lat, lon), network.SSID, network.level, isNetworkOpen(network.capabilities));
            }
            Toast.makeText(this, "📡 Всего сетей: " + visibleNetworks.size() + ", открытых: " + openNetworks.size() + "\n🗺️ На карте " + wifiSpotsCount + " точек Уфы", Toast.LENGTH_LONG).show();
        }
    }

    private boolean isNetworkOpen(String capabilities) {
        String caps = capabilities.toUpperCase();
        return !caps.contains("WEP") && !caps.contains("PSK") && !caps.contains("WPA");
    }

    private void addRealWifiMarker(GeoPoint point, String ssid, int signalStrength, boolean isOpen) {
        Marker marker = new Marker(mapView);
        marker.setPosition(point);
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);

        String signalQuality;
        if (signalStrength > -50) signalQuality = "📶 Отличный";
        else if (signalStrength > -60) signalQuality = "📶 Хороший";
        else if (signalStrength > -70) signalQuality = "📶 Средний";
        else signalQuality = "📶 Слабый";

        if (isOpen) {
            marker.setTitle("🔓 ОТКРЫТАЯ СЕТЬ (рядом с вами)");
            marker.setSnippet("📶 Имя: " + ssid +
                    "\n📊 " + signalQuality +
                    "\n🔒 Пароль: НЕ ТРЕБУЕТСЯ!" +
                    "\n⚡ Уровень: " + signalStrength + " dBm");
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_my_calendar));
        } else {
            marker.setTitle("🔒 ЗАКРЫТАЯ СЕТЬ (рядом с вами)");
            marker.setSnippet("📶 Имя: " + ssid +
                    "\n📊 " + signalQuality +
                    "\n🔑 Требуется пароль" +
                    "\n⚡ Уровень: " + signalStrength + " dBm");
            marker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_menu_close_clear_cancel));
        }

        marker.setOnMarkerClickListener((marker1, mapView1) -> {
            marker1.showInfoWindow();
            mapView1.getController().animateTo(point);
            return true;
        });

        mapView.getOverlays().add(marker);
        mapView.invalidate();
    }

    private void clearRealWifiMarkers() {
        List<Object> toRemove = new ArrayList<>();
        for (Object overlay : mapView.getOverlays()) {
            // Не удаляем маркеры карты Уфы (которые имеют иконки android.R.drawable.ic_menu_mylocation и другие)
            if (overlay instanceof Marker) {
                Marker marker = (Marker) overlay;
                String title = marker.getTitle();
                // Если это не маркер карты Уфы - удаляем
                if (title != null && (title.contains("ОТКРЫТАЯ СЕТЬ") || title.contains("ЗАКРЫТАЯ СЕТЬ"))) {
                    toRemove.add(overlay);
                }
            }
        }
        for (Object overlay : toRemove) {
            mapView.getOverlays().remove(overlay);
        }
        mapView.invalidate();
    }

    private void updateSavedNetworks(List<SavedWifiNetwork> newNetworks) {
        try {
            String json = sharedPreferences.getString(OPEN_NETWORKS_KEY, "[]");
            Type type = new TypeToken<List<SavedWifiNetwork>>() {}.getType();
            List<SavedWifiNetwork> existing = gson.fromJson(json, type);
            if (existing == null) {
                existing = new ArrayList<>();
            }
            existing.addAll(newNetworks);

            List<SavedWifiNetwork> unique = new ArrayList<>();
            for (SavedWifiNetwork network : existing) {
                boolean found = false;
                for (SavedWifiNetwork u : unique) {
                    if (u.bssid.equals(network.bssid)) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    unique.add(network);
                }
            }
            saveOpenNetworks(unique);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void saveOpenNetworks(List<SavedWifiNetwork> networks) {
        String json = gson.toJson(networks);
        sharedPreferences.edit().putString(OPEN_NETWORKS_KEY, json).apply();
    }

    private void loadSavedOpenNetworks() {
        try {
            String json = sharedPreferences.getString(OPEN_NETWORKS_KEY, "[]");
            Type type = new TypeToken<List<SavedWifiNetwork>>() {}.getType();
            List<SavedWifiNetwork> networks = gson.fromJson(json, type);
            if (networks != null) {
                for (SavedWifiNetwork network : networks) {
                    addRealWifiMarker(new GeoPoint(network.latitude, network.longitude),
                            network.ssid, network.signalStrength, true);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                setupLocationOverlay();
                Toast.makeText(this, "✅ Разрешения получены", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "❌ Разрешения не предоставлены", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        mapView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mapView.onPause();
        handler.removeCallbacksAndMessages(null);
    }
}