// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.video;

public final class Links {
    private static int n;
    private static void check(String input,String expected){
        if(!java.util.Objects.equals(TikTokLink.from(input),expected))
            throw new AssertionError("Link test #"+n);
        n++;
    }
    public static void main(String[] args){
        check(null,null);
        check("Привет",null);
        check("https://vm.tiktok.com/Example/?share_id=abc","https://vm.tiktok.com/Example/");
        check("Видео https://VT.TIKTOK.COM/F7Example/ #тест","https://vt.tiktok.com/F7Example/");
        check("https://www.tiktok.com/@example/video/12345678?lang=ru#test",
                "https://www.tiktok.com/@example/video/12345678");
        check("https://www.tiktok.com/t/xyz123/","https://www.tiktok.com/t/xyz123/");
        check("https://m.tiktok.com/v/12345678.html","https://m.tiktok.com/v/12345678.html");
        check("http://vm.tiktok.com/shared/",null);
        check("https://vm.tiktok.com.evil.invalid/share",null);
        check("https://someone@vm.tiktok.com/example",null);
        check("https://vm.tiktok.com:8080/example",null);
        check("https://vm.tiktok.com/x%2fexample",null);
        check("https://www.tiktok.com/login",null);
        check("content://example/video/12345",null);
        check("https://www.tiktok.com/@example/video/12345/../../other",null);
        check("https://www.tiktok.com/@example/video/12345%0a",null);
        check(new String(new char[9000])+"https://vm.tiktok.com/Example/",null);
        System.out.println("Link checks passed: "+n);
    }
}
