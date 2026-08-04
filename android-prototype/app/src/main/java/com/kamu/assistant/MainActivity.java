package com.kamu.assistant;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {

    private static final int REQUEST_SPEECH = 1001;
    private static final int REQUEST_CAMERA = 1002;
    private static final int REQUEST_PERMISSIONS = 1003;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private AssistantFaceView faceView;
    private TextView statusText;
    private TextView responseText;
    private EditText promptInput;
    private ImageView capturedImageView;
    private Button listenButton;
    private Button cameraButton;
    private Button sendButton;

    private TextToSpeech textToSpeech;
    private boolean ttsReady = false;
    private Bitmap capturedBitmap;

    // A chave nunca é gravada em arquivo ou no repositório. Ela vive apenas nesta sessão.
    private String apiKey = "";
    private String model = "gpt-5.6-luna";

    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                setStatus("Modo dock: carregando", AssistantFaceView.State.READY);
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                setStatus("Fora da dock", AssistantFaceView.State.IDLE);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enterImmersiveMode();

        textToSpeech = new TextToSpeech(this, this);
        setContentView(buildInterface());
        registerPowerReceiver();
        requestNeededPermissions();
        updateInitialPowerState();
    }

    private View buildInterface() {
        int padding = dp(18);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(padding, padding, padding, padding);
        root.setBackgroundColor(Color.rgb(3, 8, 14));

        TextView title = new TextView(this);
        title.setText("KAMU");
        title.setTextColor(Color.rgb(0, 255, 231));
        title.setTextSize(30f);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        root.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        faceView = new AssistantFaceView(this);
        root.addView(faceView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(230)));

        statusText = new TextView(this);
        statusText.setText("Aguardando");
        statusText.setTextColor(Color.rgb(130, 245, 235));
        statusText.setTextSize(14f);
        statusText.setGravity(Gravity.CENTER);
        root.addView(statusText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        responseText = new TextView(this);
        responseText.setText("Toque em “Configurar IA”, informe uma chave de API temporária e faça o primeiro teste.");
        responseText.setTextColor(Color.WHITE);
        responseText.setTextSize(16f);
        responseText.setGravity(Gravity.CENTER);
        responseText.setPadding(dp(8), dp(14), dp(8), dp(14));
        root.addView(responseText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        capturedImageView = new ImageView(this);
        capturedImageView.setAdjustViewBounds(true);
        capturedImageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capturedImageView.setVisibility(View.GONE);
        root.addView(capturedImageView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(140)));

        promptInput = new EditText(this);
        promptInput.setHint("Fale ou escreva para o KAMU...");
        promptInput.setHintTextColor(Color.rgb(100, 135, 140));
        promptInput.setTextColor(Color.WHITE);
        promptInput.setTextSize(16f);
        promptInput.setSingleLine(false);
        promptInput.setMinLines(2);
        promptInput.setMaxLines(4);
        promptInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        promptInput.setBackgroundColor(Color.rgb(12, 26, 34));
        root.addView(promptInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER);
        actionRow.setPadding(0, dp(12), 0, 0);

        listenButton = makeButton("🎙 Ouvir");
        cameraButton = makeButton("📷 Ver");
        sendButton = makeButton("Enviar");

        actionRow.addView(listenButton, weightedButtonParams());
        actionRow.addView(cameraButton, weightedButtonParams());
        actionRow.addView(sendButton, weightedButtonParams());
        root.addView(actionRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout settingsRow = new LinearLayout(this);
        settingsRow.setOrientation(LinearLayout.HORIZONTAL);
        settingsRow.setGravity(Gravity.CENTER);
        settingsRow.setPadding(0, dp(8), 0, 0);

        Button settingsButton = makeButton("⚙ Configurar IA");
        Button clearImageButton = makeButton("Limpar imagem");
        settingsRow.addView(settingsButton, weightedButtonParams());
        settingsRow.addView(clearImageButton, weightedButtonParams());
        root.addView(settingsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        listenButton.setOnClickListener(v -> startVoiceRecognition());
        cameraButton.setOnClickListener(v -> openCamera());
        sendButton.setOnClickListener(v -> sendToAssistant());
        settingsButton.setOnClickListener(v -> showApiDialog());
        clearImageButton.setOnClickListener(v -> clearCapturedImage());

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.addView(root);
        return scrollView;
    }

    private Button makeButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setTextSize(13f);
        button.setBackgroundColor(Color.rgb(8, 78, 83));
        button.setPadding(dp(4), dp(4), dp(4), dp(4));
        return button;
    }

    private LinearLayout.LayoutParams weightedButtonParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(52), 1f);
        params.setMargins(dp(4), 0, dp(4), 0);
        return params;
    }

    private void showApiDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(8), dp(22), 0);

        TextView warning = new TextView(this);
        warning.setText("Protótipo: a chave fica somente na memória e será apagada ao fechar o aplicativo. Não compartilhe sua chave.");
        warning.setTextSize(13f);
        warning.setPadding(0, 0, 0, dp(12));
        container.addView(warning);

        EditText keyInput = new EditText(this);
        keyInput.setHint("Chave da API (sk-...)");
        keyInput.setSingleLine(true);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        container.addView(keyInput);

        EditText modelInput = new EditText(this);
        modelInput.setHint("Modelo");
        modelInput.setSingleLine(true);
        modelInput.setText(model);
        container.addView(modelInput);

        new AlertDialog.Builder(this)
                .setTitle("Configurar inteligência artificial")
                .setView(container)
                .setPositiveButton("Usar nesta sessão", (dialog, which) -> {
                    apiKey = keyInput.getText().toString().trim();
                    String selectedModel = modelInput.getText().toString().trim();
                    if (!selectedModel.isEmpty()) {
                        model = selectedModel;
                    }
                    if (apiKey.isEmpty()) {
                        Toast.makeText(this, "A chave não foi informada.", Toast.LENGTH_SHORT).show();
                    } else {
                        setStatus("IA configurada para esta sessão", AssistantFaceView.State.READY);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void startVoiceRecognition() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale com o KAMU");
        try {
            setStatus("Ouvindo...", AssistantFaceView.State.LISTENING);
            startActivityForResult(intent, REQUEST_SPEECH);
        } catch (ActivityNotFoundException error) {
            setStatus("Reconhecimento de voz indisponível", AssistantFaceView.State.ERROR);
            Toast.makeText(this, "Não encontrei um serviço de reconhecimento de voz.", Toast.LENGTH_LONG).show();
        }
    }

    private void openCamera() {
        Intent intent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
        try {
            setStatus("Abrindo câmera...", AssistantFaceView.State.LISTENING);
            startActivityForResult(intent, REQUEST_CAMERA);
        } catch (ActivityNotFoundException error) {
            setStatus("Câmera indisponível", AssistantFaceView.State.ERROR);
            Toast.makeText(this, "Não encontrei um aplicativo de câmera.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_SPEECH) {
            if (resultCode == RESULT_OK && data != null) {
                ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (results != null && !results.isEmpty()) {
                    promptInput.setText(results.get(0));
                    setStatus("Entendido. Pronto para enviar.", AssistantFaceView.State.READY);
                }
            } else {
                setStatus("Aguardando", AssistantFaceView.State.IDLE);
            }
            return;
        }

        if (requestCode == REQUEST_CAMERA) {
            if (resultCode == RESULT_OK && data != null && data.getExtras() != null) {
                Object image = data.getExtras().get("data");
                if (image instanceof Bitmap) {
                    capturedBitmap = (Bitmap) image;
                    capturedImageView.setImageBitmap(capturedBitmap);
                    capturedImageView.setVisibility(View.VISIBLE);
                    setStatus("Imagem pronta para análise", AssistantFaceView.State.READY);
                }
            } else {
                setStatus("Aguardando", AssistantFaceView.State.IDLE);
            }
        }
    }

    private void sendToAssistant() {
        if (apiKey.isEmpty()) {
            showApiDialog();
            return;
        }

        String prompt = promptInput.getText().toString().trim();
        if (prompt.isEmpty() && capturedBitmap == null) {
            Toast.makeText(this, "Fale, escreva ou tire uma foto primeiro.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (prompt.isEmpty()) {
            prompt = "Observe esta imagem e descreva de forma útil o que está vendo. Responda em português do Brasil.";
        }

        final String finalPrompt = prompt;
        final Bitmap imageSnapshot = capturedBitmap;

        setBusy(true);
        setStatus("Pensando...", AssistantFaceView.State.THINKING);
        responseText.setText("Processando...");

        executor.execute(() -> {
            try {
                String response = callOpenAi(finalPrompt, imageSnapshot);
                runOnUiThread(() -> {
                    responseText.setText(response);
                    setStatus("Respondendo", AssistantFaceView.State.SPEAKING);
                    speak(response);
                    setBusy(false);
                });
            } catch (Exception error) {
                String message = friendlyError(error);
                runOnUiThread(() -> {
                    responseText.setText(message);
                    setStatus("Não consegui responder", AssistantFaceView.State.ERROR);
                    setBusy(false);
                });
            }
        });
    }

    private String callOpenAi(String prompt, Bitmap image) throws IOException, JSONException {
        URL url = new URL("https://api.openai.com/v1/responses");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(90_000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        connection.setRequestProperty("Content-Type", "application/json");

        JSONObject payload = new JSONObject();
        payload.put("model", model);
        payload.put("instructions",
                "Você é KAMU, um assistente de mesa amigável, direto e observador. " +
                "Responda sempre em português do Brasil. Para este protótipo, seja breve e útil.");

        JSONArray content = new JSONArray();
        JSONObject textPart = new JSONObject();
        textPart.put("type", "input_text");
        textPart.put("text", prompt);
        content.put(textPart);

        if (image != null) {
            JSONObject imagePart = new JSONObject();
            imagePart.put("type", "input_image");
            imagePart.put("image_url", bitmapToDataUrl(image));
            content.put(imagePart);
        }

        JSONObject userMessage = new JSONObject();
        userMessage.put("role", "user");
        userMessage.put("content", content);

        JSONArray input = new JSONArray();
        input.put(userMessage);
        payload.put("input", input);

        byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(body.length);
        try (OutputStream output = connection.getOutputStream()) {
            output.write(body);
        }

        int statusCode = connection.getResponseCode();
        InputStream stream = statusCode >= 200 && statusCode < 300
                ? connection.getInputStream()
                : connection.getErrorStream();
        String responseBody = readStream(stream);
        connection.disconnect();

        if (statusCode < 200 || statusCode >= 300) {
            throw new IOException("API " + statusCode + ": " + extractApiError(responseBody));
        }

        JSONObject response = new JSONObject(responseBody);
        String outputText = response.optString("output_text", "").trim();
        if (!outputText.isEmpty()) {
            return outputText;
        }

        JSONArray output = response.optJSONArray("output");
        if (output != null) {
            StringBuilder collected = new StringBuilder();
            for (int i = 0; i < output.length(); i++) {
                JSONObject item = output.optJSONObject(i);
                if (item == null) continue;
                JSONArray itemContent = item.optJSONArray("content");
                if (itemContent == null) continue;
                for (int j = 0; j < itemContent.length(); j++) {
                    JSONObject part = itemContent.optJSONObject(j);
                    if (part != null && "output_text".equals(part.optString("type"))) {
                        String text = part.optString("text", "");
                        if (!text.isEmpty()) {
                            if (collected.length() > 0) collected.append('\n');
                            collected.append(text);
                        }
                    }
                }
            }
            if (collected.length() > 0) {
                return collected.toString();
            }
        }

        return "A IA respondeu, mas este protótipo ainda não conseguiu interpretar o formato recebido.";
    }

    private String bitmapToDataUrl(Bitmap bitmap) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 72, output);
        String encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
        return "data:image/jpeg;base64," + encoded;
    }

    private String readStream(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                result.append(line);
            }
        }
        return result.toString();
    }

    private String extractApiError(String body) {
        try {
            JSONObject root = new JSONObject(body);
            JSONObject error = root.optJSONObject("error");
            if (error != null) {
                return error.optString("message", body);
            }
        } catch (JSONException ignored) {
        }
        return body.isEmpty() ? "erro sem detalhes" : body;
    }

    private String friendlyError(Exception error) {
        String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        if (detail.contains("401")) {
            return "A chave da API foi recusada. Abra “Configurar IA” e confira a chave.";
        }
        if (detail.contains("429")) {
            return "A API recusou a solicitação por limite ou saldo. Confira o faturamento da API.";
        }
        return "Erro no teste: " + detail;
    }

    private void speak(String text) {
        if (!ttsReady || textToSpeech == null) {
            setStatus("Resposta concluída", AssistantFaceView.State.READY);
            return;
        }
        String spoken = text.length() > 900 ? text.substring(0, 900) : text;
        textToSpeech.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "kamu-response");
        faceView.postDelayed(() -> setStatus("Aguardando", AssistantFaceView.State.IDLE),
                Math.min(15_000L, Math.max(2_000L, spoken.length() * 55L)));
    }

    private void setBusy(boolean busy) {
        listenButton.setEnabled(!busy);
        cameraButton.setEnabled(!busy);
        sendButton.setEnabled(!busy);
        promptInput.setEnabled(!busy);
    }

    private void clearCapturedImage() {
        capturedBitmap = null;
        capturedImageView.setImageDrawable(null);
        capturedImageView.setVisibility(View.GONE);
        setStatus("Imagem removida", AssistantFaceView.State.IDLE);
    }

    private void setStatus(String text, AssistantFaceView.State state) {
        if (statusText != null) statusText.setText(text);
        if (faceView != null) faceView.setState(state);
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = textToSpeech.setLanguage(new Locale("pt", "BR"));
            textToSpeech.setSpeechRate(0.94f);
            textToSpeech.setPitch(0.92f);
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA
                    && result != TextToSpeech.LANG_NOT_SUPPORTED;
        }
    }

    private void requestNeededPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ArrayList<String> missing = new ArrayList<>();
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.RECORD_AUDIO);
            }
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.CAMERA);
            }
            if (!missing.isEmpty()) {
                requestPermissions(missing.toArray(new String[0]), REQUEST_PERMISSIONS);
            }
        }
    }

    private void registerPowerReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(powerReceiver, filter);
        }
    }

    private void updateInitialPowerState() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return;
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        if (plugged != 0) {
            setStatus("Modo dock: carregando", AssistantFaceView.State.READY);
        }
    }

    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersiveMode();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(powerReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        executor.shutdownNow();
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        apiKey = "";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    public static class AssistantFaceView extends View {
        enum State { IDLE, READY, LISTENING, THINKING, SPEAKING, ERROR }

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mouth = new RectF();
        private State state = State.IDLE;
        private float phase = 0f;

        public AssistantFaceView(Context context) {
            super(context);
            paint.setStrokeCap(Paint.Cap.ROUND);
            postOnAnimation(this::animateFrame);
        }

        public void setState(State newState) {
            state = newState;
            invalidate();
        }

        private void animateFrame() {
            phase += 0.08f;
            invalidate();
            postOnAnimation(this::animateFrame);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float pulse = (float) Math.sin(phase) * 5f;
            float radius = Math.min(getWidth(), getHeight()) * 0.32f + pulse;

            int mainColor;
            switch (state) {
                case LISTENING: mainColor = Color.rgb(70, 170, 255); break;
                case THINKING: mainColor = Color.rgb(180, 90, 255); break;
                case SPEAKING: mainColor = Color.rgb(0, 255, 170); break;
                case ERROR: mainColor = Color.rgb(255, 70, 80); break;
                case READY: mainColor = Color.rgb(0, 255, 231); break;
                default: mainColor = Color.rgb(65, 150, 150); break;
            }

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(35, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor)));
            canvas.drawCircle(cx, cy, radius + 26f, paint);
            paint.setColor(Color.argb(70, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor)));
            canvas.drawCircle(cx, cy, radius + 12f, paint);
            paint.setColor(Color.rgb(5, 22, 28));
            canvas.drawCircle(cx, cy, radius, paint);

            paint.setColor(mainColor);
            paint.setStrokeWidth(12f);
            paint.setStyle(Paint.Style.STROKE);
            float eyeY = cy - radius * 0.18f;
            float eyeOffset = radius * 0.34f;
            canvas.drawLine(cx - eyeOffset - 14f, eyeY, cx - eyeOffset + 14f, eyeY, paint);
            canvas.drawLine(cx + eyeOffset - 14f, eyeY, cx + eyeOffset + 14f, eyeY, paint);

            float mouthWidth = radius * 0.62f;
            float mouthHeight = state == State.SPEAKING
                    ? 14f + Math.abs((float) Math.sin(phase * 2.2f)) * 24f
                    : 18f;
            mouth.set(cx - mouthWidth / 2f, cy + radius * 0.22f - mouthHeight / 2f,
                    cx + mouthWidth / 2f, cy + radius * 0.22f + mouthHeight / 2f);
            canvas.drawArc(mouth, 12f, 156f, false, paint);

            if (state == State.THINKING) {
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 8; i++) {
                    double angle = phase + i * Math.PI / 4.0;
                    float dotX = cx + (radius + 18f) * (float) Math.cos(angle);
                    float dotY = cy + (radius + 18f) * (float) Math.sin(angle);
                    paint.setAlpha(70 + i * 20);
                    canvas.drawCircle(dotX, dotY, 5f, paint);
                }
                paint.setAlpha(255);
            }
        }
    }
}
