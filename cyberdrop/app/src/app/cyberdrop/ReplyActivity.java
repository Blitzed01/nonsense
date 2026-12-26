package app.cyberdrop;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Types a reply to a notification. A page of its own, because the keyboard works there on every phone. */
public final class ReplyActivity extends Activity {
    /** What to answer; only lives as long as the process, like the notification's own button. */
    static Note.Action next;
    static Note to;

    private Note.Action action;
    private EditText field;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        action = next;
        Note n = to;
        next = null;
        to = null;
        if (action == null || n == null) {
            finish();
            return;
        }
        FrameLayout all = new FrameLayout(this);
        all.setOnClickListener(v -> finish());
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        Skin s = Looks.now();                   // like the panel it lies over apps, so it goes with the look; solid, because nothing here can blur what is below
        int icons = s.solid(Skin.ICON, Skin.CARD);
        card.setBackground(Ui.box(this, s));
        card.setClickable(true);
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 10));
        TextView who = Ui.text(this, n.app + " \u2022 " + n.title, 13, icons, false), said = Ui.text(this, n.text, 14, s.soft, false);
        who.setMaxLines(1);
        said.setMaxLines(4);
        card.addView(who);
        card.addView(said);
        CharSequence[] ready = action.input.getChoices();
        if (ready != null && ready.length > 0) {
            LinearLayout row = new LinearLayout(this);
            for (CharSequence c : ready) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                p.rightMargin = Ui.dp(this, 8);
                row.addView(Ui.button(this, s, c, false, () -> send(c, RemoteInput.SOURCE_CHOICE)), p);
            }
            HorizontalScrollView side = new HorizontalScrollView(this);
            side.setHorizontalScrollBarEnabled(false);
            side.addView(row);
            card.addView(side, Ui.wide(this, 10));
        }
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        field = new EditText(this);
        field.setId(n.key.hashCode() & 0xFFFFFF | 1);       // one per chat: what was typed then survives another "Reply" there, and only there
        field.setTextColor(s.plain);
        field.setHintTextColor(Look.TEXT2 & 0xFF000000 | s.plain & 0xFFFFFF);
        field.setTextSize(16);
        field.setTypeface(Look.regular(this));
        field.setHint(action.input.getLabel() == null ? getString(R.string.reply) : action.input.getLabel());
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setImeOptions(EditorInfo.IME_ACTION_SEND);
        field.setMaxLines(5);
        field.setBackground(null);
        line.addView(field, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        line.addView(Ui.button(this, s, getString(R.string.send), true, () -> send(field.getText().toString().trim(), RemoteInput.SOURCE_FREE_FORM_INPUT)));
        card.addView(line, Ui.wide(this, 6));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        p.bottomMargin = Ui.dp(this, 8);
        all.addView(card, p);
        Ui.clearOfBars(this, all, Ui.dp(this, 8));
        setContentView(all);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        field.requestFocus();
    }

    /** "Reply" was tapped in another notification while this page was still open. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (next != null) recreate();
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && field != null) field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, 0));
    }

    private void send(CharSequence text, int source) {
        if (text.length() == 0) return;
        Intent fill = new Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        Bundle b = new Bundle();
        b.putCharSequence(action.input.getResultKey(), text);
        RemoteInput.addResultsToIntent(action.inputs, fill, b);
        RemoteInput.setResultsSource(fill, source);
        try {
            action.intent.send(this, 0, fill, null, null, null, DropService.options());
        } catch (PendingIntent.CanceledException e) {
            Toast.makeText(this, R.string.reply_gone, Toast.LENGTH_LONG).show();
            return;
        }
        finish();
    }

    @Override protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();
    }
}
