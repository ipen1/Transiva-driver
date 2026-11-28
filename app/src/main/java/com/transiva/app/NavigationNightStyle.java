package com.transiva.app;

import java.util.Locale;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.BackgroundLayer;
import org.maplibre.android.style.layers.FillLayer;
import org.maplibre.android.style.layers.Layer;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.SymbolLayer;
import static org.maplibre.android.style.layers.PropertyFactory.*;

final class NavigationNightStyle {
    private NavigationNightStyle() {}

    static void apply(Style style) {
        for (Layer layer : style.getLayers()) {
            String id = layer.getId().toLowerCase(Locale.ROOT);
            if (layer instanceof BackgroundLayer) {
                ((BackgroundLayer) layer).setProperties(backgroundColor(0xff26364b));
            } else if (layer instanceof FillLayer) {
                int color = 0xff26364b;
                if (id.contains("water")) color = 0xff071630;
                else if (id.contains("park") || id.contains("forest") || id.contains("wood")) color = 0xff1c464d;
                else if (id.contains("landcover") || id.contains("landuse")) color = 0xff203b4b;
                else if (id.contains("building")) color = 0xff34465a;
                ((FillLayer) layer).setProperties(fillColor(color), fillOutlineColor(color));
            } else if (layer instanceof LineLayer) {
                int color = 0xff53677f;
                if (id.contains("water")) color = 0xff173950;
                else if (id.contains("boundary")) color = 0xff62778b;
                else if (id.contains("casing")) color = 0xff25374e;
                else if (id.contains("motorway") || id.contains("trunk")) color = 0xff8c785f;
                ((LineLayer) layer).setProperties(lineColor(color));
            } else if (layer instanceof SymbolLayer) {
                ((SymbolLayer) layer).setProperties(textColor(0xffdee7f2), textHaloColor(0xff142134), textHaloWidth(1.2f));
            }
        }
    }
}
