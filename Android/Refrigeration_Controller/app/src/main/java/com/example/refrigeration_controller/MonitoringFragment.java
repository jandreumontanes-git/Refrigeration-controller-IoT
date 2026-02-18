package com.example.refrigeration_controller;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.fragment.app.Fragment;

public class MonitoringFragment extends Fragment {

    public MonitoringFragment() {
        // Constructor vacío
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_monitoring, container, false);

        WebView webView = view.findViewById(R.id.web_view);

        // 1. Configuración de permisos y rendimiento
        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setLoadWithOverviewMode(true);
        webSettings.setUseWideViewPort(true);
        webSettings.setDomStorageEnabled(true);
        webSettings.setCacheMode(WebSettings.LOAD_NO_CACHE);

        // Solucionar problemas de zoom
        webSettings.setAllowFileAccess(true);
        webSettings.setAllowContentAccess(true);
        webSettings.setBuiltInZoomControls(true);

        // 2. Cliente de WebView: asegura que las URL se abren dentro de la app
        webView.setWebViewClient(new WebViewClient());

        // 3. Carga de la URL
        webView.loadUrl("http://192.168.1.200:1880/ui"); // Ip Node-Red DashBoard UI (matching MQTT server)

        return view;
    }
}