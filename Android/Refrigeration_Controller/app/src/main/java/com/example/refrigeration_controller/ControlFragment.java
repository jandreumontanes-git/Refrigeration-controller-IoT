package com.example.refrigeration_controller;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.Fragment;

import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.components.YAxis;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.github.mikephil.charting.utils.MPPointD;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ControlFragment extends Fragment {

    // --- CONFIGURACIÓN BLE (UUIDs ESTÁNDAR NORDIC UART) ---
    private static final String TARGET_DEVICE_NAME = "ESP32_Fan_Control";
    private static final UUID SERVICE_UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E");
    private static final UUID RX_CHAR_UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E"); // Escribir
    private static final UUID TX_CHAR_UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E"); // Leer

    // COLORES DE ESTILO
    private final int COLOR_NEON_GREEN = Color.parseColor("#00FF00"); // Línea
    private final int COLOR_DARK_BG = Color.parseColor("#1E1E1E");    // Fondo puntos
    private final int COLOR_TEXT_GRAY = Color.parseColor("#AAAAAA");  // Texto ejes
    private final int COLOR_GRID_GRAY = Color.parseColor("#444444");  // Rejilla
    private final int COLOR_CYAN = Color.parseColor("#26C6DA");       // Mensajes

    // UI
    private Button btnConnect;
    private TextView tvStatus;
    private LineChart chart;
    private RadioGroup radioGroupModos;
    private LinearLayout layoutManualControl;
    private TextView tvManualValue;
    private SeekBar seekBarManual;

    // Variables BLE
    private BluetoothAdapter btAdapter;
    private BluetoothLeScanner btScanner;
    private BluetoothGatt btGatt;
    private BluetoothGattCharacteristic rxCharacteristic;
    private ActivityResultLauncher<Intent> enableBtLauncher;
    private boolean isScanning = false;
    private Handler mainHandler = new Handler(Looper.getMainLooper());

    // Datos Gráfica
    private int[] tempPoints = {0, 20, 40, 60, 80, 100}; // Eje X fijo
    private int[] fanValues = {0, 0, 0, 0, 0, 0};   // Eje Y editable


    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_control, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        btnConnect = view.findViewById(R.id.btn_conector);
        tvStatus = view.findViewById(R.id.tv_estado);
        chart = view.findViewById(R.id.chart_velocidad);

        radioGroupModos = view.findViewById(R.id.radioGroupModos);
        layoutManualControl = view.findViewById(R.id.layoutManualControl);
        tvManualValue = view.findViewById(R.id.tv_manual_value);
        seekBarManual = view.findViewById(R.id.seekBarManual);

        btAdapter = BluetoothAdapter.getDefaultAdapter();
        // INTENT PARA ACTIVAR BLUETOOTH
        enableBtLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK) {
                        Toast.makeText(getContext(), "Bluetooth activado", Toast.LENGTH_SHORT).show();
                        checkPermissionsAndScan(); // Reintentamos escanear
                    } else {
                        updateStatus("Bluetooth requerido");
                    }
                });

        setupInteractiveChart(); // Configurar la gráfica táctil con estilo oscuro

        btnConnect.setOnClickListener(v -> {
            if (btGatt != null) {
                // Si ya existe una conexión, desconectamos
                disconnectBle();
            } else {
                // Si no, iniciamos el escaneo
                checkPermissionsAndScan();
            }
        });


        //  LÓGICA DE MODOS DE OPERACIÓN

        // 1. LISTENER DE LOS RADIO BUTTONS
        radioGroupModos.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.rb_auto) {
                // MODO AUTO
                layoutManualControl.setVisibility(View.GONE);
                sendData("MOD:AUTO"); // Enviamos comando claro
                chart.setAlpha(1.0f); // Gráfica visible total
                Toast.makeText(getContext(), "Modo Automático", Toast.LENGTH_SHORT).show();

            } else if (checkedId == R.id.rb_manual) {
                // MODO MANUAL
                layoutManualControl.setVisibility(View.VISIBLE);
                // Enviamos el valor actual del slider
                sendData("MOD:MAN:" + seekBarManual.getProgress());
                chart.setAlpha(0.3f); // Oscurecemos la gráfica para indicar que no se usa
                Toast.makeText(getContext(), "Control Manual Activado", Toast.LENGTH_SHORT).show();

            } else if (checkedId == R.id.rb_apagado) {
                // MODO OFF
                layoutManualControl.setVisibility(View.GONE);
                sendData("MOD:OFF");
                chart.setAlpha(0.3f);
                Toast.makeText(getContext(), "Sistema Apagado", Toast.LENGTH_SHORT).show();
            }
        });

        // 2. LISTENER DEL SLIDER (Modo Manual)
        seekBarManual.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                // Actualizamos solo el texto visualmente para que sea fluido
                tvManualValue.setText("Potencia Manual: " + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                // No es necesario, solo "OnStop"
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                // Enviamos el comando SOLO al soltar para no saturar el BLE
                if (radioGroupModos.getCheckedRadioButtonId() == R.id.rb_manual) {
                    sendData("MOD:MAN:" + seekBar.getProgress());
                }
            }
        });
    }


    // 1. LÓGICA GRÁFICA

    @SuppressLint("ClickableViewAccessibility")
    private void setupInteractiveChart() {
        // Crear puntos iniciales
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < tempPoints.length; i++) {
            entries.add(new Entry(tempPoints[i], fanValues[i]));
        }

        LineDataSet dataSet = new LineDataSet(entries, "Curva Ventilador");

        // ESTILO
        dataSet.setColor(COLOR_NEON_GREEN);        // Línea Verde Neon
        dataSet.setLineWidth(3f);
        dataSet.setCircleRadius(6f);
        dataSet.setCircleColor(COLOR_NEON_GREEN);
        dataSet.setCircleHoleColor(COLOR_DARK_BG);
        dataSet.setDrawValues(false);
        dataSet.setMode(LineDataSet.Mode.CUBIC_BEZIER);

        dataSet.setDrawFilled(true);
        dataSet.setFillColor(COLOR_NEON_GREEN);
        dataSet.setFillAlpha(30);

        LineData lineData = new LineData(dataSet);
        chart.setData(lineData);

        // --- ESTILO EJES Y FONDO ---
        chart.setBackgroundColor(Color.TRANSPARENT);
        chart.getDescription().setEnabled(false);
        chart.getLegend().setEnabled(false);
        chart.setDragEnabled(false);
        chart.setScaleEnabled(false);

        // Eje X (Abajo)
        XAxis xAxis = chart.getXAxis();
        xAxis.setPosition(XAxis.XAxisPosition.BOTTOM);
        xAxis.setAxisMinimum(0f);   // Inicio
        xAxis.setAxisMaximum(100f); // Final
        xAxis.setGranularity(20f);  // Intervalo
        xAxis.setTextColor(COLOR_TEXT_GRAY);
        xAxis.setGridColor(COLOR_GRID_GRAY);
        xAxis.setAxisLineColor(COLOR_GRID_GRAY);

        // Eje Y (Izquierda)
        YAxis leftAxis = chart.getAxisLeft();
        leftAxis.setAxisMinimum(0f);    // Inicio
        leftAxis.setAxisMaximum(100f);  // Final
        leftAxis.setTextColor(COLOR_TEXT_GRAY);
        leftAxis.setGridColor(COLOR_GRID_GRAY);
        leftAxis.setAxisLineColor(COLOR_GRID_GRAY);

        chart.getAxisRight().setEnabled(false); // Quitar eje derecho

        // DETECTOR DEL TOQUE PARA MODIFICAR PUNTOS
        chart.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_MOVE || event.getAction() == MotionEvent.ACTION_DOWN) {
                MPPointD point = chart.getTransformer(YAxis.AxisDependency.LEFT).getValuesByTouchPoint(event.getX(), event.getY());

                float touchedX = (float) point.x;
                float touchedY = (float) point.y;

                if (touchedY < 0) touchedY = 0;
                if (touchedY > 100) touchedY = 100;

                int closestIndex = -1;
                float minDistance = 10f;

                for (int i = 0; i < tempPoints.length; i++) {
                    float dist = Math.abs(tempPoints[i] - touchedX);
                    if (dist < minDistance) {
                        minDistance = dist;
                        closestIndex = i;
                    }
                }

                if (closestIndex != -1) {
                    fanValues[closestIndex] = (int) touchedY;
                    entries.get(closestIndex).setY(fanValues[closestIndex]);

                    dataSet.notifyDataSetChanged();
                    lineData.notifyDataChanged();
                    chart.notifyDataSetChanged();
                    chart.invalidate();
                }
            }
            else if (event.getAction() == MotionEvent.ACTION_UP) {
                MPPointD point = chart.getTransformer(YAxis.AxisDependency.LEFT).getValuesByTouchPoint(event.getX(), event.getY());
                int index = getClosestIndex((float)point.x);
                if (index != -1) {
                    sendData("SET:P" + index + ":" + fanValues[index]);     // Comando creado para mandar cambios a ESP32
                }
            }
            return true;
        });
    }

    private int getClosestIndex(float x) {
        for (int i = 0; i < tempPoints.length; i++) {
            if (Math.abs(tempPoints[i] - x) < 10) return i;
        }
        return -1;
    }


    // 2. LÓGICA BLUETOOTH (BLE)
    private void checkPermissionsAndScan() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(getContext(), Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED ||
                    ActivityCompat.checkSelfPermission(getContext(), Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}, 101);
                return;
            }
        } else {
            if (ActivityCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 101);
                return;
            }
        }
        // CHEQUEO DE BLUETOOTH ENCENDIDO
        if (btAdapter != null && !btAdapter.isEnabled()) {
            Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            enableBtLauncher.launch(enableBtIntent);
            return;
        }

        startScan();
    }

    @SuppressLint("MissingPermission")
    private void startScan() {
        if (btGatt != null) { btGatt.disconnect(); btGatt = null; }

        btScanner = btAdapter.getBluetoothLeScanner();
        if (btScanner == null) {
            updateStatus("BT Apagado");
            return;
        }

        isScanning = true;
        updateStatus("Escaneando...");
        btnConnect.setEnabled(false);

        mainHandler.postDelayed(this::stopScan, 10000);
        btScanner.startScan(scanCallback);
    }

    @SuppressLint("MissingPermission")
    private void stopScan() {
        if (isScanning && btScanner != null) {
            btScanner.stopScan(scanCallback);
            isScanning = false;
            btnConnect.setEnabled(true);
            if (btGatt == null) updateStatus("No encontrado");
        }
    }

    @SuppressLint("MissingPermission")
    private void disconnectBle() {
        if (btGatt != null) {
            btGatt.disconnect();
            btGatt.close(); // Importante: Liberar recursos
            btGatt = null;
        }

        if (btScanner != null && isScanning) {
            btScanner.stopScan(scanCallback);
            isScanning = false;
        }

        // Actualizar UI a estado "Desconectado"
        updateStatus("Desconectado por usuario");
        resetUI();
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = device.getName();

            if (name != null && name.equals(TARGET_DEVICE_NAME)) {
                updateStatus("Encontrado. Conectando...");
                stopScan();
                btGatt = device.connectGatt(getContext(), false, gattCallback);
            }
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                updateStatus("Conectado. Buscando servicios...");
                gatt.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                updateStatus("Desconectado");
                btGatt = null;
                getActivity().runOnUiThread(() -> {
                    btnConnect.setEnabled(true);
                    btnConnect.setBackgroundColor(Color.parseColor("#4A90E2")); // Volver a azul
                    btnConnect.setText("CONECTAR");
                });
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                BluetoothGattService service = gatt.getService(SERVICE_UUID);
                if (service != null) {
                    rxCharacteristic = service.getCharacteristic(RX_CHAR_UUID);
                    BluetoothGattCharacteristic txChar = service.getCharacteristic(TX_CHAR_UUID);

                    if (txChar != null) {
                        gatt.setCharacteristicNotification(txChar, true);
                        BluetoothGattDescriptor descriptor = txChar.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805F9B34FB"));
                        if (descriptor != null) {
                            descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            gatt.writeDescriptor(descriptor);
                        }
                    }

                    updateStatus("Conectado");

                    // Delay para asegurar que la notificación está activa
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        sendData("GET");    // Comando creado para que la ESP32 nos mande la config.
                    }, 2000);


                }
            }
        }
        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            byte[] data = characteristic.getValue();
            String msg = new String(data);
            mainHandler.post(() -> processIncomingData(msg));
        }
    };

    @SuppressLint("MissingPermission")
    private void sendData(String cmd) {
        if (btGatt != null && rxCharacteristic != null) {
            rxCharacteristic.setValue(cmd);
            rxCharacteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            btGatt.writeCharacteristic(rxCharacteristic);
        }
    }

    private void processIncomingData(String msg) {
        if (msg.startsWith("SY:")) {    // Comando creado para recibir Config de la ESP32
            try {
                String valStr = msg.substring(3).trim();
                String[] parts = valStr.split(",");
                LineData data = chart.getData();
                LineDataSet set = (LineDataSet) data.getDataSetByIndex(0);

                for (int i = 0; i < parts.length && i < fanValues.length; i++) {
                    fanValues[i] = Integer.parseInt(parts[i]);
                    set.getEntryForIndex(i).setY(fanValues[i]);
                }
                data.notifyDataChanged();
                chart.notifyDataSetChanged();
                chart.invalidate();
                Toast.makeText(getContext(), "Curva Sincronizada", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Log.e("BT", "Error sync", e);
            }
        }
    }

    private void updateStatus(String msg) {
        mainHandler.post(() -> {
            tvStatus.setText(msg);

            if (msg.contains("Listo") || msg.contains("Sincronizado") || msg.contains("Conectado")) {
                btnConnect.setBackgroundColor(COLOR_NEON_GREEN); // Verde
                btnConnect.setText("DESCONECTAR");
                btnConnect.setTextColor(Color.BLACK);
                btnConnect.setEnabled(true); // Asegurar que esté habilitado
            }
            // Si estamos escaneando (y no ha conectado aún)
            else if (msg.contains("Escaneando") || msg.contains("Buscando")) {
                btnConnect.setEnabled(false);
                btnConnect.setText("...");
                btnConnect.setBackgroundColor(Color.GRAY);
            }
        });
    }

    // Metodo para resetear la UI, volver a estado inicial
    private void resetUI() {
        mainHandler.post(() -> {
            btnConnect.setEnabled(true);
            btnConnect.setBackgroundColor(Color.parseColor("#4A90E2")); // Azul Original
            btnConnect.setText("CONECTAR");
            btnConnect.setTextColor(Color.WHITE);

            // Restart de la gráfica
            resetChartData();
        });
    }

    // Metodo para resetear la grafica
    private void resetChartData() {
        // 1. Resetear los valores internos a 0
        for (int i = 0; i < fanValues.length; i++) {
            fanValues[i] = 0;
        }

        // 2. Refrescar la gráfica visualmente
        updateChartData();
    }

    // Actualiza la gráfica visualmente
    private void updateChartData() {
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < tempPoints.length; i++) {
            entries.add(new Entry(tempPoints[i], fanValues[i]));
        }

        LineDataSet dataSet;
        if (chart.getData() != null && chart.getData().getDataSetCount() > 0) {
            dataSet = (LineDataSet) chart.getData().getDataSetByIndex(0);
            dataSet.setValues(entries);
            chart.getData().notifyDataChanged();
            chart.notifyDataSetChanged();
        } else {
            dataSet = new LineDataSet(entries, "Curva Ventilador");

            dataSet.setColor(COLOR_NEON_GREEN);
            dataSet.setLineWidth(3f);
            dataSet.setCircleRadius(6f);
            dataSet.setCircleColor(COLOR_NEON_GREEN);
            dataSet.setCircleHoleColor(COLOR_DARK_BG);
            dataSet.setDrawValues(false);
            dataSet.setMode(LineDataSet.Mode.CUBIC_BEZIER);

            dataSet.setDrawFilled(true);
            dataSet.setFillColor(COLOR_NEON_GREEN);
            dataSet.setFillAlpha(30);

            LineData lineData = new LineData(dataSet);
            chart.setData(lineData);
        }

        chart.invalidate();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                checkPermissionsAndScan();
            } else {
                updateStatus("Permisos denegados");
            }
        }
    }

}