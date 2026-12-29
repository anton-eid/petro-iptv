package com.petro.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

/**
 * The only screen where the three details are typed. They stay on the device.
 * Also the screen the player returns to when a stream fails and the address
 * needs to be entered differently.
 */
public class LoginActivity extends Activity {

    private Prefs prefs;
    private EditText serverField, userField, passField;
    private Button signIn;
    private TextView status;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiFit.wrap(base));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        boolean edit = getIntent().getBooleanExtra("edit", false);
        boolean adding = getIntent().getBooleanExtra("addProfile", false);
        if (!edit && !adding && prefs.hasLogin()) {
            startActivity(new Intent(this, DashboardActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_login);

        serverField = (EditText) findViewById(R.id.server);
        userField = (EditText) findViewById(R.id.username);
        passField = (EditText) findViewById(R.id.password);
        signIn = (Button) findViewById(R.id.signIn);
        status = (TextView) findViewById(R.id.status);

        if (edit) {
            serverField.setText(prefs.server());
            userField.setText(prefs.user());
            status.setText(R.string.edit_hint);
        }

        signIn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doLogin();
            }
        });
        passField.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    doLogin();
                    return true;
                }
                return false;
            }
        });
        if (edit) serverField.requestFocus();
        else serverField.requestFocus();
    }

    private void openChannels() {
        startActivity(new Intent(this, DashboardActivity.class));
        finish();
    }

    private void doLogin() {
        final String server = serverField.getText().toString().trim();
        final String user = userField.getText().toString().trim();
        final String pass = passField.getText().toString();
        if (TextUtils.isEmpty(server) || TextUtils.isEmpty(user) || TextUtils.isEmpty(pass)) {
            status.setText(R.string.error_fields);
            return;
        }
        setBusy(true);
        status.setText(R.string.checking);
        XtreamClient.login(server, user, pass, new XtreamClient.Cb<String>() {
            public void ok(String base) {
                if (isFinishing()) return;
                // The address that actually answered is what gets saved, and shown.
                serverField.setText(base);
                prefs.saveProfile(base, user, pass);
                openChannels();
            }

            public void fail(String message) {
                if (isFinishing()) return;
                setBusy(false);
                status.setText(message);
            }
        }, new XtreamClient.Step() {
            public void on(final String address) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (!isFinishing()) status.setText(getString(R.string.trying, address));
                    }
                });
            }
        });
    }

    private void setBusy(boolean busy) {
        signIn.setEnabled(!busy);
        signIn.setText(busy ? R.string.checking : R.string.sign_in);
        serverField.setEnabled(!busy);
        userField.setEnabled(!busy);
        passField.setEnabled(!busy);
    }
}
