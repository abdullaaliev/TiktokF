// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

public final class WindowGateTest {
    private static int count;
    private static void verify(boolean condition,String message) {
        count++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        WindowGate<Object> windows=new WindowGate<>();
        Object feed=new Object(), form=new Object(), other=new Object();
        verify(!windows.resume(form),"Unregistered screen");
        windows.focus(form,true);
        verify(windows.current()==null,"Form cannot inherit home actions");
        windows.register(feed);
        windows.focus(feed,true);
        verify(windows.current()==null,"Not yet resumed");
        verify(windows.resume(feed),"Main window");
        windows.focus(feed,true);
        verify(windows.current()==feed,"Focused main window");
        windows.register(other);
        verify(windows.current()==feed,"Recreating a second window cannot replace the foreground one");
        windows.resume(other);
        windows.focus(other,true);
        windows.focus(feed,false);
        windows.pause(feed);
        verify(windows.current()==other,"Late callbacks in multi-window");
        windows.focus(other,false);
        verify(windows.current()==null,"Permission dialog focus loss");
        windows.focus(other,true);
        verify(!windows.resume(form) && windows.current()==null,"Form cancels queued checks");
        windows.pause(other);
        windows.focus(other,true);
        verify(windows.current()==null,"Paused activity cannot present");
        windows.destroy(other);
        verify(!windows.resume(other),"Destroyed activity cannot regain eligibility");
        verify(windows.resume(feed),"Returning to feed");
        windows.focus(feed,true);
        verify(windows.current()==feed,"Focus after returning");
        verify(WindowGate.sameOwner(feed,feed,true,false),"Picked action stayed in place");
        verify(!WindowGate.sameOwner(feed,form,true,false),"Sharing cannot jump to a new screen");
        verify(!WindowGate.sameOwner(null,null,true,false),"Collected windows");
        verify(!WindowGate.sameOwner(feed,feed,false,false),"Focus loss");
        verify(!WindowGate.sameOwner(feed,feed,true,true),"Destroyed owner");
        verify(PauseMode.resolve(false,false,false,false,false)==PauseMode.ACTIVE,"Normal");
        verify(PauseMode.resolve(false,true,false,true,false)==PauseMode.WILL_PAUSE,"Pending pause");
        verify(PauseMode.resolve(true,true,false,true,false)==PauseMode.PAUSED,"Paused");
        verify(PauseMode.resolve(true,false,false,false,false)==PauseMode.WILL_RESUME,"Pending resume");
        verify(PauseMode.resolve(false,false,false,false,true)==PauseMode.LOCKED,"Respect time limit");
        verify(PauseMode.resolve(false,true,false,true,true)==PauseMode.LOCKED,"New time limit");
        verify(PauseMode.resolve(true,true,true,true,false)==PauseMode.RECOVERY,"Protect automatic recovery");
        verify(PauseMode.resolve(true,false,false,true,false)==PauseMode.RECOVERY,"External recovery marker");
        for(PauseMode a:PauseMode.values()) for(PauseMode b:PauseMode.values()) {
            boolean mutable=a==PauseMode.ACTIVE || a==PauseMode.PAUSED || a.pending();
            verify(a.accepts(b)==(mutable && a==b),"Recheck mode on confirmation");
        }
        System.out.println("Window and pause checks passed: "+count);
    }
}
