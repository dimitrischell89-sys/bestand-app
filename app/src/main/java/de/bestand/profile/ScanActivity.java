package de.bestand.profile;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.FrameLayout;

import com.journeyapps.barcodescanner.CaptureManager;
import com.journeyapps.barcodescanner.DecoratedBarcodeView;
import com.journeyapps.barcodescanner.camera.CameraSettings;

/** Barcode scanner with continuous autofocus and a torch button. */
public class ScanActivity extends Activity {
    private CaptureManager capture;
    private DecoratedBarcodeView view;
    private boolean torch = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        view = new DecoratedBarcodeView(this);
        root.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            final Button t = new Button(this);
            t.setText("💡");
            t.setTextSize(26);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(Color.parseColor("#FFCC00"));
            t.setBackground(bg);
            int size = (int) (72 * getResources().getDisplayMetrics().density);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END);
            int m = (int) (24 * getResources().getDisplayMetrics().density);
            lp.setMargins(m, m, m, m * 4);
            t.setOnClickListener(v -> {
                torch = !torch;
                if (torch) view.setTorchOn(); else view.setTorchOff();
            });
            root.addView(t, lp);
        }
        setContentView(root);

        capture = new CaptureManager(this, view);
        capture.initializeFromIntent(getIntent(), savedInstanceState);

        CameraSettings cs = view.getBarcodeView().getCameraSettings();
        cs.setAutoFocusEnabled(true);
        cs.setFocusMode(CameraSettings.FocusMode.CONTINUOUS);
        cs.setBarcodeSceneModeEnabled(true);
        cs.setMeteringEnabled(true);
        cs.setExposureEnabled(true);
        view.getBarcodeView().setCameraSettings(cs);

        capture.decode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        capture.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        capture.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        capture.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        capture.onSaveInstanceState(outState);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        capture.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return view.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event);
    }
}
