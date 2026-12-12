package com.kaon.orangecheckservice;

import com.kaon.orangecheckservice.IAndroidTVACallback;

// Descriptor: com.kaon.orangecheckservice.IAndroidTVA
// Transaction order verified against KAON OrangeCheckService 0.3.7 / Suricata stub.
interface IAndroidTVA {
    String registLogin(String userId, String password);
    String getSerialNumber();
    String getCurrentCookie();
    void registCallback(String packageName, IAndroidTVACallback callback);
    String getLivePlayingInfo();
}
