package com.gowal.app;

import org.json.JSONObject;

interface SignalTransport {
    void send(JSONObject message);
    void close();
}
