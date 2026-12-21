// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

/** Fixed choices only. No account data, credentials, callbacks or external input. */
enum SignInOptions {
    FRIENDS("Через друзей", "Минимум два друга в TikTok", "После нажатия «Начать» у друзей будет один час. TikTok сообщает, что после подтверждения вход выполнится автоматически.",
        "На экране входа нажмите «?» и выберите «Восстановление аккаунта».",
        "Введите почту и нажмите «Поиск». Если кнопки не видно, сверните клавиатуру.",
        "Внизу нажмите «Нет доступа?» → «Попросите друзей подтвердить вашу личность».",
        "Когда друзья будут готовы, нажмите «Начать» и передайте им только инструкцию TikTok."),
    PHONE("По телефону", "Есть доступ к привязанному номеру", "Убедитесь, что на этот номер можно получить СМС.",
        "На экране входа нажмите «?» → «Восстановление аккаунта».",
        "Введите свою почту. Сверните клавиатуру и нажмите «Поиск».",
        "Проверьте последние цифры номера. Если это ваш номер, выберите «Телефон» и следуйте подсказкам TikTok.",
        "Вводите код только в TikTok. Если появилось ограничение, остановитесь."),
    DEVICE("Другое устройство", "Если вы уже вошли в TikTok", "На другом устройстве должен быть открыт этот же аккаунт. Выходить из него не нужно.",
        "В TiktokF нажмите «?» → «Восстановление аккаунта».",
        "Введите почту, сверните клавиатуру и нажмите «Поиск».",
        "Если доступен пункт «Подтвердить на другом устройстве», нажмите «Отправить» рядом с ним.",
        "На втором устройстве проверьте запрос. Подтверждайте только свой вход."),
    EXTERNAL("Сайт и TikTok Lite", "Вход отдельно от TiktokF", "Сеанс останется на сайте или в TikTok Lite. Утилита не переносит его в TiktokF.",
        "Проверьте адрес www.tiktok.com в браузере. Если сайт предложит открыть приложение, выберите «Не сейчас», чтобы остаться на сайте.",
        "В Google Play можно посмотреть TikTok Lite от TikTok Pte. Ltd. Доступность зависит от региона.");

    static final String WEB = "https://www.tiktok.com/login";
    static final String LITE = "https://play.google.com/store/apps/details?id=com.zhiliaoapp.musically.go";
    final String name, heading, note;
    final String[] steps;

    SignInOptions(String name,String heading,String note,String... steps){
        this.name=name;this.heading=heading;this.note=note;this.steps=steps;
    }

    static SignInOptions restore(int index) {
        return index>=0 && index<values().length ? values()[index] : FRIENDS;
    }

    static boolean wide(int widthDp,float fontScale) {
        return widthDp>=Math.max(740,Math.round(680*fontScale));
    }

    static boolean maySplit(int sdk, int widthDp, boolean alreadySplit) {
        return sdk>=32 && widthDp>=700 && !alreadySplit;
    }
}
