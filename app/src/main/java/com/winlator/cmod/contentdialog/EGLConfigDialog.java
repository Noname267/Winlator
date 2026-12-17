package com.winlator.cmod.contentdialog;

import android.util.Log;
import android.view.View;
import android.widget.CheckBox;
import android.widget.Spinner;
import com.winlator.cmod.R;
import android.content.Context;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.KeyValueSet;

public class EGLConfigDialog extends ContentDialog {
    public static String DEFAULT_CONFIG = "surfaceFormat=bgra8" + ",textureFilter=linear";
    private Context context;
    
    public EGLConfigDialog(View anchor) {
        super(anchor.getContext(), R.layout.egl_config_dialog);
        context = anchor.getContext();
        setIcon(R.drawable.icon_settings);
        Spinner sDisplayDriver = anchor.getRootView().findViewById(R.id.SDisplayDriver);
        String driverName = sDisplayDriver != null && sDisplayDriver.getSelectedItem() != null
                ? sDisplayDriver.getSelectedItem().toString() : "EGL";
        setTitle(driverName + " " + context.getString(R.string.configuration));
       
        final Spinner sSurfaceFormat = findViewById(R.id.SSurfaceFormat);
        final Spinner sTextureFilter = findViewById(R.id.STextureFilter);
        final boolean vulkan = driverName.equalsIgnoreCase("vulkan");
        final Spinner sPresentMode = findViewById(R.id.SPresentMode);
        if (vulkan) {
            findViewById(R.id.TVPresentMode).setVisibility(View.VISIBLE);
            sPresentMode.setVisibility(View.VISIBLE);
        }
        
        String tag = anchor.getTag().toString();
        KeyValueSet config = parseConfig(anchor.getTag());
        
        AppUtils.setSpinnerSelectionFromIdentifier(sSurfaceFormat, config.get("surfaceFormat"));
        AppUtils.setSpinnerSelectionFromIdentifier(sTextureFilter, config.get("textureFilter"));
        AppUtils.setSpinnerSelectionFromIdentifier(sPresentMode, config.get("presentMode", "fifo"));
        
        setOnConfirmCallback(() -> {
            config.put("surfaceFormat", sSurfaceFormat.getSelectedItem().toString());
            config.put("textureFilter", sTextureFilter.getSelectedItem().toString());
            if (vulkan) config.put("presentMode", sPresentMode.getSelectedItem().toString());
            anchor.setTag(config.toString());
        });
    }
    
    public static KeyValueSet parseConfig(Object config) {
        String data = config != null && !config.toString().isEmpty() ? config.toString() :  DEFAULT_CONFIG;
        return new KeyValueSet(data);
    }
}
