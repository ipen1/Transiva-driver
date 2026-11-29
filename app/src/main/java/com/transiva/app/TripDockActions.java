package com.transiva.app;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

/** Keeps visible trip actions the same size and wraps the row when labels need more room. */
final class TripDockActions extends ViewGroup {
    private final int gap;
    private int columns;
    private int cellHeight;

    TripDockActions(Context context) {
        super(context);
        gap = dp(4);
    }

    void addAction(Button button, String label) {
        // A live unread count must not change the grid geometry.
        button.setTag(label);
        addView(button, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int count = 0;
        int minWidth = dp(48);
        int lineHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            Button button = (Button) getChildAt(i);
            if (button.getVisibility() == GONE) continue;
            count++;
            String label = (String) button.getTag();
            minWidth = Math.max(minWidth, (int) Math.ceil(button.getPaint().measureText(label)) + dp(8));
            lineHeight = Math.max(lineHeight, button.getLineHeight());
        }
        columns = TripDockSizing.columns(width, count, minWidth, gap);
        if (count == 0) {
            setMeasuredDimension(width, 0);
            return;
        }

        int rows = (count + columns - 1) / columns;
        cellHeight = Math.max(dp(54), lineHeight * 2 + dp(30));

        int index = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View button = getChildAt(i);
            if (button.getVisibility() == GONE) continue;
            int column = index++ % columns;
            int cellWidth = TripDockSizing.cellStart(width, columns, gap, column + 1)
                    - TripDockSizing.cellStart(width, columns, gap, column) - gap;
            button.measure(MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(cellHeight, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(width, rows * cellHeight + (rows - 1) * gap);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int index = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View button = getChildAt(i);
            if (button.getVisibility() == GONE) continue;
            int x = TripDockSizing.cellStart(getWidth(), columns, gap, index % columns);
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) x = getWidth() - x - button.getMeasuredWidth();
            int y = (index++ / columns) * (cellHeight + gap);
            button.layout(x, y, x + button.getMeasuredWidth(), y + cellHeight);
        }
    }

    private int dp(int size) {
        return DriverResponsiveUi.dp(getContext(), size);
    }
}
