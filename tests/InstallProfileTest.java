// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

public final class InstallProfileTest {
    private static int assertions;
    private static void check(boolean ok) {
        if(!ok)throw new AssertionError("Check "+assertions);
        assertions++;
    }
    public static void main(String[] args) {
        InstallProfile a=InstallProfile.TEST, b=InstallProfile.STABLE;
        check(InstallProfile.forSize(a.size)==a);
        check(InstallProfile.forSize(b.size)==b);
        check(InstallProfile.forSize(a.size-1)==null);
        check(InstallProfile.forSize(b.size+1)==null);
        check(!a.matches(b.size,a.hash));
        check(!a.matches(a.size,b.hash));
        check(!b.matches(a.size,a.hash));
        check(a.matches(a.size,a.hash));
        check(InstallProfile.conflict(true,b.code,a).equals("NEWER_BASE"));
        check(InstallProfile.conflict(false,b.code,a).equals("OTHER_SIGNER"));
        check(InstallProfile.conflict(true,a.code,b)==null);
        check(InstallProfile.conflict(true,a.code,a)==null);
        InstallProfile first=InstallProfile.YOU, fixed=InstallProfile.FIX;
        check(InstallProfile.forSize(first.size)==first);
        check(InstallProfile.forSize(fixed.size)==fixed);
        check(InstallProfile.forSize(fixed.size+1)==null);
        check(InstallProfile.MAX_SIZE==fixed.size);
        check(!first.matches(first.size,fixed.hash));
        check(!fixed.matches(first.size,first.hash));
        check(fixed.code>b.code && b.code>first.code);
        check(InstallProfile.conflict(true,b.code,first).equals("NEWER_BASE"));
        check(InstallProfile.conflict(true,b.code,fixed)==null);
        check(InstallProfile.conflict(true,first.code,fixed)==null);
        check(InstallProfile.conflict(false,b.code,fixed).equals("OTHER_SIGNER"));
        check(InstallProfile.conflict(true,fixed.code+1,fixed).equals("NEWER_BASE"));
        for(String key:new String[]{"VERSION_DOWNGRADE","UPDATE_INCOMPATIBLE","CONFLICTING_PROVIDER",
                "DUPLICATE_PERMISSION","INSUFFICIENT_STORAGE","NO_MATCHING_ABIS",
                "USER_RESTRICTED","VERIFICATION_FAILURE"}) {
            String token="INSTALL_FAILED_"+key;
            String message="/data/path "+token+": example@example.invalid";
            String code=InstallProfile.status(5,message,-1);
            check(code.equals("STATUS_5 / "+token));
            check(InstallProfile.explanation(code)!=null);
        }
        check(InstallProfile.status(2,null,9).equals("STATUS_2 / VERIFICATION_9"));
        check(InstallProfile.status(4,"package:example INSTALL_PARSE_FAILED_NO_CERTIFICATES: invalid",-1)
            .equals("STATUS_4 / INSTALL_PARSE_FAILED_NO_CERTIFICATES"));
        check(InstallProfile.status(1,"no status /data/path",-1).equals("STATUS_1"));
        check(InstallProfile.explanation("STATUS_1")==null);
        System.out.println("Installer checks passed: "+assertions);
    }
}
