package com.oneuibook.prism;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;


/** In-memory examples for the story viewer. No playable URIs and no writes to the listening log. */
final class RecapPreview {
    private RecapPreview() {}

    static View picker(MainActivity m) {
        LinearLayout box = RecapUi.card(m);
        box.setLayoutParams(RecapUi.cardLp());
        box.addView(Ui.text(m, m.getString(R.string.rc_sample_note), 13f, Ui.medium, Ui.text2()));
        LinearLayout row = new LinearLayout(m);
        row.setPadding(0, Ui.dp(10), 0, 0);
        box.addView(row, Widgets.MW);
        String[] seasons = m.getResources().getStringArray(R.array.rc_seasons);
        int[] minutes = {0, 8742, 9385, 8026};
        for (int i = 0; i < 4; i++) {   // spring, summer, fall and the year's end
            boolean annual = i == 3;
            int sub = annual ? 1 : i + 2;
            TextView button = Ui.text(m, annual ? m.getString(R.string.rc_sample_year) : seasons[sub - 1],
                    14, Ui.bold, annual ? 0xFFFFE5A4 : Ui.text());
            button.setGravity(Gravity.CENTER);
            button.setBackground(Ui.round(annual ? 0xFF291E48 : Ui.chip(), 20));
            button.setOnClickListener(v -> RecapStory.preview(m,
                    annual ? RecapSample.year() : RecapSample.season(sub, minutes[sub - 1])));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(42), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(5);
            row.addView(button, lp);
        }
        return box;
    }
}
