// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only these complete release files may be passed to PackageInstaller. */
final class InstallProfile {
    static final InstallProfile YOU = new InstallProfile(
        "You 1.0", "47.9.3", 2024709030L, 390976562L,
        "c16f2a36d3321a49e17369d8e3643854c9afc9fe7074507f8a5b64e37063b2aa", "blocksYou.bin");
    static final InstallProfile FIX = new InstallProfile(
        "You 1.0.1", "47.9.3", 2024801031L, 390980658L,
        "90da4ed0defd95d190bb2fb5bc9b10fb138b2f2333acddbf11d39568540a8392", "blocksFix.bin");
    static final InstallProfile TEST = new InstallProfile(
        "1.3.2", "47.9.3", 2024709030L, 382828398L,
        "edfaa4bdecc404bd753f30f1771d6cd7952e16f8b361faaee087dc90f06d7800", "blocks479.bin");
    static final InstallProfile STABLE = new InstallProfile(
        "1.3.1", "48.1.3", 2024801030L, 388438840L,
        "e3947536022d101aa69d846a3429b1c578743d211aeed6242c177944e0ab53ff", "blocks.bin");
    static final long MAX_SIZE = Math.max(Math.max(TEST.size,STABLE.size),Math.max(YOU.size,FIX.size));
    final String version, base, hash, blocks;
    final long code, size;
    private InstallProfile(String version,String base,long code,long size,String hash,String blocks) {
        this.version=version; this.base=base; this.code=code;
        this.size=size; this.hash=hash; this.blocks=blocks;
    }
    static InstallProfile forSize(long bytes) {
        if(bytes==YOU.size)return YOU;
        if(bytes==FIX.size)return FIX;
        if(bytes==TEST.size)return TEST;
        if(bytes==STABLE.size)return STABLE;
        return null;
    }
    boolean matches(long bytes,String actual) {
        return bytes==size && hash.equals(actual);
    }
    static String conflict(boolean sameSigner,long currentCode,InstallProfile requested) {
        if(!sameSigner)return "OTHER_SIGNER";
        if(currentCode>requested.code)return "NEWER_BASE";
        return null;
    }
    // Never put a package dump, a file path or raw OEM messages on the clipboard.
    private static final Pattern FAILURE=Pattern.compile("\\bINSTALL_(?:FAILED|PARSE_FAILED)_[A-Z0-9_]{1,80}\\b");
    static String status(int status,String message,int verification){
        Matcher match=FAILURE.matcher(message==null?"":message);
        return "STATUS_"+status+(match.find()?" / "+match.group():"")+
                (verification>=0?" / VERIFICATION_"+verification:"");
    }
    static String explanation(String reason) {
        if(reason==null)return null;
        if(reason.contains("INSTALL_FAILED_VERSION_DOWNGRADE") || reason.equals("NEWER_BASE"))
            return "Android помнит более высокий номер версии. Для TiktokF You выберите выпуск 1.0.1. Если он уже выбран, проверьте другие профили и «Защищённую папку». Сохраните рабочую копию.";
        if(reason.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
            return "Android не принимает подпись обновления. Даже после удаления значка могут остаться данные или копия в другом профиле. Проверьте «Защищённую папку» и рабочий профиль. Пока ничего не удаляйте.";
        if(reason.contains("INSTALL_FAILED_CONFLICTING_PROVIDER") || reason.contains("INSTALL_FAILED_DUPLICATE_PERMISSION"))
            return "Имена компонентов или разрешений APK уже заняты. Проверьте список приложений, включая отключённые и другие профили. Скопируйте код ошибки.";
        if(reason.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE"))
            return "Android не смог выделить место для установки. Проверьте свободное место во внутренней памяти.";
        if(reason.contains("INSTALL_FAILED_NO_MATCHING_ABIS"))
            return "Android не поддерживает архитектуру этого APK. Нужна поддержка ARM64.";
        if(reason.contains("INSTALL_FAILED_USER_RESTRICTED") || reason.contains("INSTALL_FAILED_VERIFICATION_FAILURE"))
            return "Android ограничил установку. Посмотрите сообщение системы или администратора устройства. Оставьте защиту включённой.";
        return null;
    }
}
