package com.transiva.app;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.transiva.app.driver.domain.DriverDashboardState;
import com.transiva.app.driver.domain.DriverClusterStatus;

final class DashboardClusterGrid {
    private DashboardClusterGrid() {}

    static void render(DriverDashboardActivity host, LinearLayout clusterGrid, DriverDashboardState state) {
        if (clusterGrid == null) return;
        clusterGrid.removeAllViews();

        java.util.List<DriverClusterStatus> rows = new java.util.ArrayList<>();
        if (state != null && state.clusters != null) {
            for (DriverClusterStatus row : state.clusters) {
                if (row == null || row.id <= 0) continue;
                if (state.currentRegionId > 0 && row.regionId > 0 && row.regionId != state.currentRegionId) continue;
                rows.add(row);
            }
        }

        if (rows.isEmpty()) {
            TextView empty = host.text("Cluster akan mengikuti database setelah lokasi tersinkron.", 11, "#64748B", false);
            empty.setPadding(host.dp(8), host.dp(12), host.dp(8), host.dp(12));
            clusterGrid.addView(empty, new LinearLayout.LayoutParams(-2, -2));
            return;
        }

        for (int i = 0; i < rows.size(); i++) {
            DriverClusterStatus row = rows.get(i);
            int drivers = row.activeDrivers;
            boolean current = state != null && state.currentClusterId == row.id;
            String name = host.clean(row.name).isEmpty() ? "Cluster " + row.id : row.name.replace("/", "/\n");

            LinearLayout box = new LinearLayout(host);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            // Compact cluster chip: tetap terbaca di layar kecil tanpa membuat
            // panel Area Ramai terlalu tinggi/lebar.
            box.setPadding(host.dp(6), host.dp(5), host.dp(6), host.dp(5));

            int accent = host.clusterAccent(drivers);
            int fill = host.mixWithWhite(accent, current ? 0.87f : 0.94f);
            box.setBackground(host.roundStrokeColor(fill, accent, host.dp(14), current ? 2 : 1));

            TextView number = host.text("ID " + row.id, 10, "#FFFFFF", true);
            number.setGravity(Gravity.CENTER);
            number.setBackground(host.roundStrokeColor(accent, accent, host.dp(999), 1));
            box.addView(number, new LinearLayout.LayoutParams(host.dp(36), host.dp(22)));

            TextView label = host.text(name, 11, "#0B3A78", true);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(host.dp(84), -2);
            labelLp.topMargin = host.dp(3);
            box.addView(label, labelLp);

            TextView count = host.text(drivers + " driver aktif", 10, "#475569", false);
            count.setGravity(Gravity.CENTER);
            box.addView(count);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(host.dp(96), -2);
            if (i > 0) lp.setMargins(host.dp(5), 0, 0, 0);
            clusterGrid.addView(box, lp);
        }
    }
}
