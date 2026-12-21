// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.video;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Only starts the system picker. No background media or notification reader. */
public final class VideoTile extends TileService {
    static final String PICK="dev.tiktokf.video.PICK";
    @Override public void onStartListening(){
        super.onStartListening();
        Tile t=getQsTile();
        if(t!=null){
            t.setState(Tile.STATE_INACTIVE);
            t.setLabel(getString(R.string.tile));
            t.setContentDescription(getString(R.string.tile));
            t.updateTile();
        }
    }
    @Override public void onClick(){
        super.onClick();
        if(isLocked())unlockAndRun(this::open);
        else open();
    }
    private void open(){
        Intent i=new Intent(this,Video.class).setAction(PICK)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if(Build.VERSION.SDK_INT>=34){
            startActivityAndCollapse(PendingIntent.getActivity(this,7,i,
                    PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
        }else startActivityAndCollapse(i);
    }
}
