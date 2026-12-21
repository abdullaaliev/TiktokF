// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import static dev.tiktokf.check.SignInOptions.*;

/** Run locally with the JDK. No device, accounts, credentials or network needed. */
public final class SignInOptionsTest {
    private static int checked;
    private static void check(boolean ok,String meaning){
        if(!ok)throw new AssertionError(meaning);
        checked++;
    }

    public static void main(String[] args) throws Exception {
        Set<String> seen=new HashSet<>();
        for (SignInOptions option:SignInOptions.values()) {
            check(restore(option.ordinal())==option,"Choice persists across resize");
            check(seen.add(option.name),"Choices have distinct labels");
            check(option.steps.length>0,"Nonempty directions");
        }
        check(restore(-1)==FRIENDS && restore(Integer.MAX_VALUE)==FRIENDS,"Safe fallback for a stale selection");
        check(!wide(360,1f) && !wide(690,1f),"Narrow or split-screen window");
        check(wide(979,1f) && !wide(800,1.35f),"Wide mode accounts for text size");
        check(!maySplit(31,980,false),"No full-screen split request before 12L");
        check(!maySplit(37,680,false),"Small displays open normally");
        check(!maySplit(37,980,true),"No nested split request");
        check(maySplit(32,980,false) && maySplit(37,980,false),"Request an adjacent pane on large screens");
        check(WEB.equals("https://www.tiktok.com/login"),"Only the fixed login page");
        check(LITE.equals("https://play.google.com/store/apps/details?id=com.zhiliaoapp.musically.go"),
                "Only the official Lite listing");
        Element root=DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("diagnostic/AndroidManifest.xml")).getDocumentElement();
        NodeList permissions=root.getElementsByTagName("uses-permission");
        check(permissions.getLength()==1 && "android.permission.REQUEST_INSTALL_PACKAGES".equals(
                ((Element)permissions.item(0)).getAttribute("android:name")),"The utility remains offline");
        NodeList activities=root.getElementsByTagName("activity");
        boolean found=false;
        for(int i=0;i<activities.getLength();i++){
            Element activity=(Element)activities.item(i);
            if(".SignIn".equals(activity.getAttribute("android:name"))){
                found=true;
                check("false".equals(activity.getAttribute("android:exported")),"Internal activity only");
                check(activity.getElementsByTagName("intent-filter").getLength()==0,"No external callbacks");
            }
        }
        check(found && root.getElementsByTagName("service").getLength()==0,"No background sign-in service");
        System.out.println("Sign-in helper: "+checked+" checks passed");
    }
}
