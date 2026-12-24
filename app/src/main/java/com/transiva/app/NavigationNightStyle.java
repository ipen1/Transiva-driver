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
                ((BackgroundLayer) layer).setProperties(backgroundColor(dark?0xff263a43:0xffdfebdf));
            } else if (layer instanceof FillLayer) {
                int color, outline;
                if (id.contains("building")) {
                    color=dark?0xff7895aa:0xffffffff; outline=dark?0xff20394f:0xff81968b;
                } else if (id.contains("water")) {
                    color=outline=dark?0xff17475f:0xffa4d6e7;
                } else if (id.contains("park") || id.contains("forest") || id.contains("wood")) {
                    color=outline=dark?0xff31574b:0xffb5d5b2;
                } else if (id.contains("residential") || id.contains("landuse")) {
                    color=outline=dark?0xff354b56:0xffbbc6c1;
                } else if (id.contains("landcover")) {
                    color=outline=dark?0xff29473f:0xffd6e5d6;
                } else continue;
                ((FillLayer) layer).setProperties(fillColor(color),fillOutlineColor(outline));
            } else if (layer instanceof LineLayer) {
                int color;
                if (id.contains("water")) color=dark?0xff25617c:0xffa4d6e7;
                else if (id.contains("boundary")) color=dark?0xff62778b:0xffbbc9c2;
                else if (id.contains("casing")) color=dark?0xff263b4d:0xffaab7bd;
                else if (id.contains("motorway") || id.contains("trunk")) color=dark?0xff887656:0xfff0e0b9;
                else if (id.contains("road") || id.contains("street") || id.contains("highway") || id.contains("transportation")) color=dark?0xff526b80:0xfff9fcff;
                else continue;
                ((LineLayer) layer).setProperties(lineColor(color));
            } else if (layer instanceof SymbolLayer && (id.contains("label") || id.contains("name") || id.contains("place") || id.contains("poi"))) {
                if(id.contains("poi")&&(id.contains("shop")||id.contains("business")||id.contains("food")||id.contains("restaurant"))) {
                    float min=Math.max(layer.getMinZoom(),15.5f);if(min<layer.getMaxZoom())layer.setMinZoom(min);
                }
                ((SymbolLayer) layer).setProperties(textColor(dark?0xffdce7f1:0xff465968),textHaloColor(dark?0xff142233:0xfff8fbf9),textHaloWidth(1.2f));
            }
        }
    }
}
