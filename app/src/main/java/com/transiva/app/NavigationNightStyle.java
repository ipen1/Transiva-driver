package com.transiva.app;

import java.util.Locale;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.BackgroundLayer;
import org.maplibre.android.style.layers.FillLayer;
import org.maplibre.android.style.layers.Layer;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.SymbolLayer;
import static org.maplibre.android.style.layers.PropertyFactory.*;

/** Premium day/night styling applied only to known basemap categories before
 * navigation creates live route, location and surveyed-road overlays. */
final class NavigationNightStyle {
    private NavigationNightStyle() {}
    static void apply(Style style) { apply(style,true); }
    static void apply(Style style, boolean dark) {
        for (Layer layer : style.getLayers()) {
            String id = layer.getId().toLowerCase(Locale.ROOT);
            if (layer instanceof BackgroundLayer) {
                ((BackgroundLayer) layer).setProperties(backgroundColor(dark?0xff1a2939:0xffedf3ee));
            } else if (layer instanceof FillLayer) {
                int color, outline;
                if (id.contains("building")) {
                    color=dark?0xff45596b:0xffffffff; outline=dark?0xff60788c:0xffbccac4;
                } else if (id.contains("water")) {
                    color=outline=dark?0xff17465f:0xffa9d5e4;
                } else if (id.contains("park") || id.contains("forest") || id.contains("wood")) {
                    color=outline=dark?0xff294d46:0xffb8d8ba;
                } else if (id.contains("landcover") || id.contains("landuse") || id.contains("residential")) {
                    color=outline=dark?0xff284740:0xffd1dfd6;
                } else continue;
                ((FillLayer) layer).setProperties(fillColor(color),fillOutlineColor(outline));
            } else if (layer instanceof LineLayer) {
                int color;
                if (id.contains("water")) color=dark?0xff25617c:0xffa9d5e4;
                else if (id.contains("boundary")) color=dark?0xff62778b:0xffbbc9c2;
                else if (id.contains("casing")) color=dark?0xff263a4b:0xffc3cdd1;
                else if (id.contains("motorway") || id.contains("trunk")) color=dark?0xff806b4c:0xffe2d0a8;
                else if (id.contains("road") || id.contains("street") || id.contains("highway") || id.contains("transportation")) color=dark?0xff526b80:0xfff9fcff;
                else continue;
                ((LineLayer) layer).setProperties(lineColor(color));
            } else if (layer instanceof SymbolLayer && (id.contains("label") || id.contains("name") || id.contains("place") || id.contains("poi"))) {
                ((SymbolLayer) layer).setProperties(textColor(dark?0xffdce7f1:0xff526579),textHaloColor(dark?0xff142233:0xfff9fcfa),textHaloWidth(1.2f));
            }
        }
    }
}
