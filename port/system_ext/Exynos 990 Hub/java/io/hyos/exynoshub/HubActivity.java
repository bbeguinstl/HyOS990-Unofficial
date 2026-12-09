package io.hyos.exynoshub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class HubActivity extends Activity {
    private static final int PICK_FONT = 401;
    private static final int EXPORT_CAMERA = 402;
    private int canvas;
    private int card;
    private int foreground;
    private int muted;
    private int accent;
    private boolean detail;

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private LinearLayout screen;
    private boolean busy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        canvas = dark ? 0xff0d1424 : 0xfff2f5fb;
        card = dark ? 0xff19263b : Color.WHITE;
        foreground = dark ? 0xffeff5ff : 0xff101d38;
        muted = dark ? 0xffb0c2dc : 0xff455575;
        accent = dark ? 0xff8fb7ff : 0xff224cb9;
        getWindow().setStatusBarColor(canvas);
        getWindow().setNavigationBarColor(canvas);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        home();
    }

    @Override public void onBackPressed() {
        if (detail) home(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        background.shutdownNow();
        super.onDestroy();
    }

    private void page(String title, boolean back) {
        detail = back;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(canvas);
        scroll.setFillViewport(true);
        screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(22), dp(12), dp(22), dp(28));
        if (back) {
            TextView up = text("‹  Exynos 990 Hub", 16, accent, true);
            up.setPadding(0, dp(12), 0, dp(12));
            up.setOnClickListener(view -> home());
            screen.addView(up);
        }
        TextView heading = text(title, 32, foreground, true);
        heading.setPadding(0, dp(18), 0, dp(14));
        heading.setAccessibilityHeading(true);
        screen.addView(heading);
        scroll.addView(screen);
        setContentView(scroll);
    }

    private void home() {
        page("Exynos 990 Hub", false);
        LinearLayout device = new LinearLayout(this);
        device.setGravity(Gravity.CENTER_VERTICAL);
        device.setPadding(dp(16), dp(16), dp(16), dp(16));
        device.setBackground(cardBackground(20));
        ImageView chip = new ImageView(this);
        chip.setImageResource(getApplicationInfo().icon);
        chip.setScaleType(ImageView.ScaleType.CENTER_CROP);
        chip.setBackground(cardBackground(12));
        chip.setClipToOutline(true);
        device.addView(chip, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(14), 0, 0, 0);
        TextView model = text("Galaxy S20 series", 18, foreground, true);
        TextView build = text("HyOS990 Unofficial", 14, muted, false);
        labels.addView(model);
        labels.addView(build);
        device.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        screen.addView(device);
        background.execute(() -> {
            String name = Diagnostics.prop("ro.hyos.name");
            String version = Diagnostics.prop("ro.hyos.version");
            runOnUiThread(() -> {
                if (!"Unavailable".equals(name)) model.setText(name);
                if (!"Unavailable".equals(version)) build.setText("HyOS990 Unofficial · " + version);
            });
        });
        section("DIAGNOSTICS");
        for (Diagnostics.Area area : Diagnostics.Area.values()) {
            row(area.name, Diagnostics.status(this, area), () -> capture(area));
        }
        section("PORT TOOLS");
        row("Boot history", "Recent Android boot events and kernel uptime", this::bootHistory);
        row("Update channel", "ROM version, device and installer slot", this::updateChannel);
        row("Camera profile", "Open GCam or export the profile for this model", this::cameraProfile);
        section("CUSTOMIZATION");
        row("System font", "Import a TrueType or OpenType font", this::fonts);
        row("HyperCeiler", "Appearance and behavior", () -> openComponent("com.sevtinge.hyperceiler", "com.sevtinge.hyperceiler.ui.SplashActivity"));
        row("HyperLight", "Glass and lighting effects", () -> openComponent("com.kiminonawa.HyperLight", "com.kiminonawa.HyperLight.MainActivity"));
        row("Fingerprint Catalogue", "Fingerprint icons and animations", () -> launch("com.custombeta.fingerprintcataloge"));
        String launcherTools = "com.miui.home.kashi.ext";
        if (getPackageManager().getLaunchIntentForPackage(launcherTools) != null) {
            row("Rust Launcher", "Launcher appearance and behavior", () -> launch(launcherTools));
        }
        row("Customization status", "LSPosed setup and runtime state", this::customizationStatus);
    }

    private void capture(Diagnostics.Area area) {
        SharedPreferences capture = getSharedPreferences("capture", MODE_PRIVATE);
        long started = capture.getLong("elapsed", 0);
        boolean running = area.name().equals(capture.getString("area", "")) && started > 0
                && started <= SystemClock.elapsedRealtime();
        page(area.name, true);
        note(Diagnostics.status(this, area));
        if (!running) {
            note("Start the test, reproduce the issue in Settings, then return here to preview the results.");
            row("Start test", null, () -> {
                capture.edit().putString("area", area.name()).putLong("elapsed", SystemClock.elapsedRealtime())
                        .putLong("wall", System.currentTimeMillis()).apply();
                capture(area);
            });
        } else {
            row("Open system settings", null, () -> openSettings(area));
            row("Finish and preview", null, () -> finishCapture(area, started, capture.getLong("wall", 0)));
            row("Discard test", null, () -> { capture.edit().clear().apply(); capture(area); });
        }
    }

    private void openSettings(Diagnostics.Area area) {
        switch (area) {
            case WIFI: startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); break;
            case FINGERPRINT:
                try { startActivity(new Intent(Settings.ACTION_BIOMETRIC_ENROLL)); }
                catch (RuntimeException e) { startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
                break;
            case SIM: startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); break;
            case NFC: startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); break;
            case FACE: startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); break;
        }
    }

    private void finishCapture(Diagnostics.Area area, long elapsed, long wall) {
        if (busy) return;
        busy = true;
        page("Report preview", true);
        note("Collecting events…");
        background.execute(() -> {
            String report = Diagnostics.report(this, area, wall, elapsed);
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) return;
                getSharedPreferences("capture", MODE_PRIVATE).edit().clear().apply();
                page("Report preview", true);
                note(report);
                row("Share ZIP", null, () -> share(report));
            });
        });
    }

    private void share(String report) {
        try {
            File temporary = File.createTempFile("diagnostics-", ".zip", getCacheDir());
            try {
                try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(temporary))) {
                    zip.putNextEntry(new ZipEntry("diagnostics.txt"));
                    zip.write(report.getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
                File output = new File(getCacheDir(), "diagnostics.zip");
                Files.move(temporary.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                temporary.delete();
            }
            Intent share = new Intent(Intent.ACTION_SEND).setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, ReportProvider.URI).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(ClipData.newUri(getContentResolver(), "Exynos 990 diagnostics", ReportProvider.URI));
            startActivity(Intent.createChooser(share, "Share diagnostics"));
        } catch (IOException e) {
            Toast.makeText(this, "The diagnostic ZIP could not be written.", Toast.LENGTH_LONG).show();
        }
    }

    private void bootHistory() {
        page("Boot history", true);
        String history = getSharedPreferences("boot_history", MODE_PRIVATE).getString("entries", "");
        note(history.isEmpty() ? "The next Android boot will be recorded here." : history);
    }

    private void fonts() {
        page("System font", true);
        File font = FontModule.selected(this);
        if (font.isFile()) {
            TextView sample = note("The quick brown fox jumps over the lazy dog.\n0123456789 · Áéçõ");
            sample.setTextSize(24);
            try {
                Typeface selected = new Typeface.Builder(font).build();
                if (selected != null) sample.setTypeface(selected);
            } catch (RuntimeException e) {
                sample.setText("Preview unavailable. Choose another font.");
            }
            row("Apply font", "Changes take effect after restarting", () -> confirmFont(false));
        }
        row("Choose .ttf or .otf", null, () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "application/font-sfnt", "application/octet-stream"});
            startActivityForResult(pick, PICK_FONT);
        });
        row("Restore system font", null, () -> confirmFont(true));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null || busy) return;
        if (request == EXPORT_CAMERA) {
            exportCameraProfile(data);
            return;
        }
        if (request != PICK_FONT) return;
        busy = true;
        background.execute(() -> {
            String error = null;
            try { FontModule.importFont(this, data.getData()); }
            catch (IOException | RuntimeException e) { error = e instanceof IOException ? e.getMessage() : "Android could not load this font."; }
            final String message = error;
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) return;
                fonts();
                if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            });
        });
    }

    private void cameraProfile() {
        page("Camera profile", true);
        note("In GCam, use its Configs menu to import the XML for your Galaxy.");
        row("Open GCam", null, () -> launch("com.samsung.android.scan3d"));
        row("Save camera profile", null, () -> {
            Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/xml").putExtra(Intent.EXTRA_TITLE, "HyOS990-GCam.xml");
            startActivityForResult(save, EXPORT_CAMERA);
        });
    }

    private void exportCameraProfile(Intent data) {
        busy = true;
        background.execute(() -> {
            boolean saved = false;
            try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
                if (output == null) throw new IOException("Document unavailable");
                Files.copy(new File("/product/etc/hyos/gcam_config.xml").toPath(), output);
                saved = true;
            } catch (IOException | RuntimeException ignored) {
                // The user can choose another document provider or check available storage.
            }
            final boolean success = saved;
            runOnUiThread(() -> {
                busy = false;
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(this, success ? "Camera profile saved." : "Could not save camera profile.",
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void confirmFont(boolean restore) {
        new AlertDialog.Builder(this).setTitle(restore ? "Restore system font" : "Apply system font")
                .setMessage("KernelSU may ask you to approve root access. The change takes effect after restarting.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(restore ? "Restore" : "Apply", (dialog, which) -> changeFont(restore)).show();
    }

    private void changeFont(boolean restore) {
        if (busy) return;
        busy = true;
        background.execute(() -> {
            String result;
            try {
                if (restore) FontModule.restore(this); else FontModule.apply(this);
                result = "Font change queued. Restart the phone to apply it.";
            } catch (IOException e) {
                result = e.getMessage();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result = "The font change was interrupted.";
            }
            final String message = result;
            runOnUiThread(() -> {
                busy = false;
                if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            });
        });
    }

    private void updateChannel() {
        page("Update channel", true);
        TextView info = note("Reading device information…");
        background.execute(() -> {
            String value = Diagnostics.identity() + "\n\n" + Diagnostics.prop("ro.hyos.ota.manifest");
            runOnUiThread(() -> info.setText(value));
        });
        row("Open system updater", null, () -> {
            Intent update = new Intent().setClassName("com.android.updater", "com.android.updater.UpdateActivity")
                    .putExtra("caller", "Settings").putExtra("page_label", 1);
            try { startActivity(update); }
            catch (RuntimeException e) {
                Toast.makeText(this, "System Updater could not be opened.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void customizationStatus() {
        page("Customization status", true);
        TextView info = note("Reading the runtime status…");
        row("Open KernelSU Next", "In Superuser, select Show system apps to see the bundled tools.",
                () -> launch("com.rifsxd.ksunext"));
        background.execute(() -> {
            String state = Diagnostics.prop("sys.hyos.customization");
            String value;
            switch (state) {
                case "ready": value = "LSPosed started. The initial app scopes and KernelSU profiles are configured."; break;
                case "reboot_required": value = "Runtime staged. Restart the phone once to start LSPosed."; break;
                case "existing_runtime": value = "An existing customization runtime was detected. Its settings were kept."; break;
                case "profiles_pending": value = "LSPosed is running. Check the app profiles in KernelSU Next."; break;
                case "disabled": value = "The managed LSPosed runtime is disabled."; break;
                case "failed": value = "Runtime setup reported an error. A diagnostic report can help identify the cause."; break;
                default: value = "Runtime status is unavailable.";
            }
            runOnUiThread(() -> info.setText(value));
        });
    }

    private void launch(String pkg) {
        Intent app = getPackageManager().getLaunchIntentForPackage(pkg);
        if (app == null) {
            Toast.makeText(this, "This app is unavailable.", Toast.LENGTH_SHORT).show();
            return;
        }
        try { startActivity(app); }
        catch (RuntimeException e) { Toast.makeText(this, "This app could not be opened.", Toast.LENGTH_SHORT).show(); }
    }

    private void openComponent(String pkg, String activity) {
        try { startActivity(new Intent(Intent.ACTION_MAIN).setClassName(pkg, activity)); }
        catch (RuntimeException e) { launch(pkg); }
    }

    private void section(String heading) {
        TextView view = text(heading, 13, accent, true);
        view.setPadding(0, dp(18), 0, dp(8));
        view.setAccessibilityHeading(true);
        screen.addView(view);
    }

    private TextView note(String message) {
        TextView view = text(message, 15, muted, false);
        view.setPadding(0, dp(8), 0, dp(12));
        screen.addView(view);
        return view;
    }

    private void row(String title, String subtitle, Runnable action) {
        LinearLayout entry = new LinearLayout(this);
        entry.setOrientation(LinearLayout.HORIZONTAL);
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setPadding(dp(15), dp(13), dp(15), dp(13));
        entry.setBackground(new RippleDrawable(ColorStateList.valueOf(0x338fb7ff), cardBackground(16), null));
        entry.setMinimumHeight(dp(54));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(title, 17, foreground, true));
        if (subtitle != null) labels.addView(text(subtitle, 14, muted, false));
        entry.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        entry.addView(text("›", 25, accent, false));
        entry.setFocusable(true);
        entry.setOnClickListener((View view) -> action.run());
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.bottomMargin = dp(7);
        screen.addView(entry, layout);
    }

    private GradientDrawable cardBackground(int corner) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(card);
        drawable.setCornerRadius(dp(corner));
        return drawable;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
