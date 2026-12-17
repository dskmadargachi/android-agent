package com.therajesh.agent;
// Notification Accept/Reject actions for a customer Wi-Fi send request
// (v2.30). The same decision is available in Tools -> Wi-Fi Share ->
// Customer Receive card. Reject = no files are received from that customer.
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ApprovalReceiver extends BroadcastReceiver {
  public void onReceive(Context ctx, Intent intent) {
    if (intent == null) return;
    String session = intent.getStringExtra("session");
    boolean accept = intent.getBooleanExtra("accept", false);
    CustomerReceive.decide(session, accept);
  }
}
