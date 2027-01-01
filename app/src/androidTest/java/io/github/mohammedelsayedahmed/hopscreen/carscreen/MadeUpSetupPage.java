package io.github.mohammedelsayedahmed.hopscreen.carscreen;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

/** The setup page of MadeUpSetupWidget, with one button for each way out. */
public class MadeUpSetupPage extends Activity {
    public static final String FINISH = "Finish the made-up setup";
    public static final String LEAVE = "Leave the made-up setup";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        // In the middle, away from the bars of the phone.
        page.setGravity(android.view.Gravity.CENTER);
        page.addView(button(FINISH, RESULT_OK));
        page.addView(button(LEAVE, RESULT_CANCELED));
        setContentView(page);
    }

    private Button button(String text, int result) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setOnClickListener(view -> {
            setResult(result);
            finish();
        });
        return button;
    }
}
