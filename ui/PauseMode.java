// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

/** Separate the effective mode of the running process from a saved change. */
enum PauseMode {
    ACTIVE("дополнения включены","Приостановить дополнения"),
    PAUSED("дополнения на паузе","Вернуть дополнения"),
    WILL_PAUSE("пауза после перезапуска","Применить паузу"),
    WILL_RESUME("включение после перезапуска","Включить дополнения"),
    RECOVERY("защитная пауза HushFeed",null),
    LOCKED("пауза недоступна из-за лимита времени",null),
    UNAVAILABLE("настройки HushFeed недоступны",null);

    final String status,button;
    PauseMode(String status,String button){this.status=status;this.button=button;}
    boolean pending(){return this==WILL_PAUSE || this==WILL_RESUME;}
    boolean targetPaused(){return this==ACTIVE || this==WILL_PAUSE;}

    static PauseMode resolve(boolean runningPaused,boolean savedPause,boolean autoPause,
                             boolean pausedAtStart,boolean locked) {
        if (autoPause || pausedAtStart!=savedPause) return RECOVERY;
        if (locked && !runningPaused) return LOCKED;
        if (runningPaused!=savedPause) return savedPause ? WILL_PAUSE : WILL_RESUME;
        return runningPaused ? PAUSED : ACTIVE;
    }

    // Only the four explicitly actionable states can be changed from the shortcut.
    boolean accepts(PauseMode observed) {
        return button!=null && this==observed;
    }
}
