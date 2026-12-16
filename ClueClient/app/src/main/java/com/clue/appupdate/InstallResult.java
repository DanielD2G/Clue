package com.clue.appupdate;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

import com.clue.ui.ClueToast;
import com.limelight.R;

/**
 * CLUE: Android's answer to {@link AppUpdateInstall}'s install session. It first asks for the
 * user's confirmation: this opens Android's screen for it. A refusal or a failure says so; on
 * success Android replaces the app, which ends this process.
 */
public final class InstallResult extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirm);
            }
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            return; // installed, or the user said no on Android's screen
        }
        String text = context.getString(R.string.clue_app_update_not_installed);
        Activity a = AppUpdateInstall.starter.get();
        if (a != null && !a.isFinishing() && !a.isDestroyed()) {
            ClueToast.show(a, text);
        } else {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show();
        }
    }
}
