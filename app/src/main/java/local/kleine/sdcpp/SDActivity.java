package local.kleine.sdcpp;

import static java.lang.Math.max;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.util.DisplayMetrics;
import android.view.Choreographer;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public class SDActivity extends AppCompatActivity {
    public static final int EXIT_CODE_DO_RESTART = 1001;
    private SDViewModel vm = null;
    private ArrayList<String> logList = null;
    private static sdIOThread sd_thread = null;
    private final Activity myActivity;
    private LinearLayout rootLayout;
    private View mDecor;
    private Window mWindow;

    // order should correspond spinSel[]
    private final static int
            SPINSEL_MODEL = 0,
            SPINSEL_SAMPLER = 1,
            SPINSEL_SCHEDULER = 2,
            SPINSEL_EXTENSION = 3,
            SPINSEL_QUANTIZER = 4;
    // spinner selection cache, indexes should correspond SPINSEL_*
    private final String[] spinSel = new String[]{
            "",
            null,
            null,
            DEFAULT_EXT,
            DEFAULT_QUANTIZER
    };

    private String sdProgramPath, libPath, sdFileName; // Note: "sd" or "sd_cli" executable needs renaming because it is now located inside jniLibs
    private final static String libVendorPath = "/vendor/lib64";  // no support possible for 32 bit with openCL
    private final static String ChklibopenCL = "libchkopenCL.so";
    private final static String SDlibopenCL = "libsdopenCL.so";
    private final static String SDlib = "libsd.so";
    private final static String DEFAULT_EXT = ".jpg";
    private final static String DEFAULT_QUANTIZER = "default";  // see @array/quant_entries
    private File nativeLibDir;
    protected final String sdWorkPath = android.os.Environment.
            getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS).
            getAbsolutePath();
    private final static String anySpace = /* Build.VERSION.SDK_INT < Build.VERSION_CODES.N ?
                    "[\\s\\t\\n\\r\\f\\xA0\\x0B\\x85\\u1680\\u180e\\u2000-\\u200a\\u202f\\u205f\\u3000\\u2028\\u2029]" :  //*/
            "\\s";

    private EditText promptEditor, negativeEditor, seedEditor, stepsEditor,
            widthEditor, heightEditor, cfgscaleEditor, optionsEditor, t5xxlEditor, llmEditor, vaeEditor, clip_lEditor;
    private CheckBox taesdchecker, taesdXLchecker, embeddchecker, gpuchecker, writeCmdlineChecker, vaetilingchecker, convdirectchecker;
    private View wrapperView;
    private ListView sdLogView;
    private View coverView;
    private Button closeButton;
    private Spinner sampler_spinner;
    private Spinner scheduler_spinner;
    private Spinner model_spinner;
    private Spinner ext_spinner;
    private Spinner quant_spinner;
    private ImageView imageOutputView;
    private ArrayAdapter<String> arrayAdapter;

    // see @array/sampler_entries
    private static final String SAMPLER_LCM = "lcm";
    // see @array/scheduler_entries
    private static final String SCHEDULER_DISCRETE = "discrete";
    private static final String SCHEDULER_SGM_UNIFORM = "sgm_uniform";

    public SDActivity() {
        super();
        myActivity = this;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        vm = new ViewModelProvider(this).get(SDViewModel.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && !Environment.isExternalStorageManager()) {
            setContentView(R.layout.activity_permissions);
            Button requestPermissionButton = findViewById(R.id.requestPermissionButton);
            requestPermissionButton.setOnClickListener(v -> {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    Uri uri = Uri.fromParts("package", getPackageName(), null);
                    intent.setData(uri);
                    activityResultLauncher.launch(intent);
                } catch (Exception e) {
                    Toast.makeText(this, "Error requesting permission: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                /* && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M  //*/// min sdk == 24
                && !haveOldPermissions()) {
            setContentView(R.layout.activity_permissions);
            Button requestPermissionButton = findViewById(R.id.requestPermissionButton);
            // shouldShowRequestPermissionRationale() logic:
            // 1st launch     -> false
            // agree          -> false
            // 1st rejection  -> true (user probably needs an explanation)
            // 2nd+ rejection -> false
            if (shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                // the user rejected once, on 2nd reject the access will be
                // disabled permanently, therefore redirecting to settings
                requestPermissionButton.setText(R.string.application_settings);
                requestPermissionButton.setOnClickListener(v -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        Uri uri = Uri.fromParts("package", getPackageName(), null);
                        intent.setData(uri);
                        activityResultLauncher.launch(intent);
                    } catch (Exception e) {
                        Toast.makeText(this, "Error opening settings" + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
            } else {
                // 1st launch, suggest to open permission request
                requestPermissionButton.setText(R.string.request_write);
                requestPermissionButton.setOnClickListener(v -> {
                    try {
                        permissionRequestLauncher.launch(new String[]{
                                Manifest.permission.READ_EXTERNAL_STORAGE,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        });
                    } catch (Exception e) {
                        Toast.makeText(this, "Error requesting permissions" + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
            }
        } else {
            runSDcpp();
        }
    }

    final boolean haveNewPermissions() {
        // true if Android 11+ and have full access permissions
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && Environment.isExternalStorageManager();
    }

    final boolean haveOldPermissions() {
        // true if Android 6...10 and have read + write permissions
        return /* Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && //*/// min sdk == 24
                Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                        && PackageManager.PERMISSION_GRANTED == checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                        && PackageManager.PERMISSION_GRANTED == checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE);
    }

    final ActivityResultLauncher<Intent> activityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (haveNewPermissions() || haveOldPermissions()) {
                    runSDcpp();
                } else {
                    setResult(EXIT_CODE_DO_RESTART);
                    finish();
                }
            });

    final ActivityResultLauncher<String[]> permissionRequestLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            permissions -> {
                // can be simplified to haveOldPermissions()
                if (/*  Build.VERSION.SDK_INT < Build.VERSION_CODES.M || //*/
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ||
                                (Boolean.TRUE.equals(permissions.get(Manifest.permission.READ_EXTERNAL_STORAGE)) &&
                                        Boolean.TRUE.equals(permissions.get(Manifest.permission.WRITE_EXTERNAL_STORAGE)))) {
                    runSDcpp();
                } else {
                    setResult(EXIT_CODE_DO_RESTART);
                    finish();
                }
            });

    final View.OnClickListener cancelGenerationListener = new View.OnClickListener() {
        @Override
        public void onClick(View v) {
            coverView.setOnTouchListener(null);
            coverView.setVisibility(View.GONE);
            restoreScreenBrightness();
            if (sd_thread != null) {
                sd_thread.processDestroy();
            }
            Intent intent = new Intent(SDActivity.this, MainActivity.class);
            intent.putExtra("result", "ready");
            setResult(RESULT_OK, intent);  // do not restart, notification will be in subFinished()
            // waiting for sdIOThread to show all toasts before SDActivity.finish()
            // with 1 second timeout
            new Thread() {
                public void run() {
                    long t0 = System.currentTimeMillis();
                    while (sd_thread != null && sd_thread.isRunning
                            && System.currentTimeMillis() - t0 < 1000) {
                        try {
                            //noinspection BusyWait
                            Thread.sleep(100);
                        } catch (Exception ignored) {
                        }
                    }
                    runOnUiThread(() -> {
                        sd_thread = null;
                        finish();
                    });
                }
            }.start();
        }
    };

    private void setupLogWindow() {
        // setup, common for settings and log/result views
        ActionBar ab = getSupportActionBar();
        if (ab != null) {
            ab.hide();                                                      // request all visible space available
        }

        // not needed, rotations are handled
        //setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LOCKED); // needed for sd log output

        setContentView(R.layout.activity_main);
        sdLogView = findViewById(R.id.sdLogView);
        logList = (sd_thread == null) ? new ArrayList<>()
                : new ArrayList<>(sd_thread.outputArrayList);
        arrayAdapter = new ArrayAdapter<>(this, R.layout.custom_list_item, R.id.output_item_line, logList);
        sdLogView.setAdapter(arrayAdapter);
        imageOutputView = findViewById(R.id.outputImageView);
        coverView = findViewById(R.id.coverView);
        closeButton = findViewById(R.id.closeButton);
        wrapperView = findViewById(R.id.wrapperView);
        rootLayout = findViewById(R.id.root_layout);

        mWindow = getWindow();  // we have single window, except dialogs
        mDecor = mWindow.getDecorView();  // for main window ui flags

        // setting insets listener before adjusting insets
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {  // Android 11+
            rootLayout.setOnApplyWindowInsetsListener((@NonNull View v, @NonNull WindowInsets insets) -> {
                Insets i = insets.getInsets(FULLSCREEN_INSETS_MASK |
                        (sd_thread == null ? WindowInsets.Type.ime() : 0)  // keyboard should not cover text fields
                );
                rootLayout.setPadding(i.left,
                        insets.isVisible(WindowInsets.Type.statusBars()) | insets.isVisible(WindowInsets.Type.navigationBars())
                                ? i.top : 0,
                        i.right,
                        i.bottom);
                return WindowInsets.CONSUMED;
            });
        } else {  // Android 6...10
            rootLayout.setOnApplyWindowInsetsListener((@NonNull View v, @NonNull WindowInsets insets) -> {
                rootLayout.setPadding(insets.getStableInsetLeft(),
                        (mDecor.getSystemUiVisibility() & FULLSCREEN_FLAGS_MASK) != 0
                                ? 0 : insets.getStableInsetTop(),
                        insets.getStableInsetRight(),
                        insets.getStableInsetBottom());
                WindowInsets i = WindowInsetsCompat.CONSUMED.toWindowInsets();
                return i != null ? i : insets.consumeSystemWindowInsets();
            });
        }
        // setting edge-to-edge permanently, on Android 15+ is no-op
        rootLayout.post(() -> {  // running in post() to make sure that window is attached
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {  // Android 9+ supports cutouts
                WindowManager.LayoutParams lp = mWindow.getAttributes();
                lp.layoutInDisplayCutoutMode = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ?  // Android 11+
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS :
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                mWindow.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {  // 11+
                mWindow.setDecorFitsSystemWindows(false);
                WindowInsetsController c = mWindow.getInsetsController();
                if (c != null) {
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);  // enabling navibar auto-dismiss
                }
            } else {  // 6...10
                mDecor.setSystemUiVisibility(mDecor.getSystemUiVisibility()
                        | EDGE_TO_EDGE_FLAGS | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
        });
    }

    @SuppressLint("SetTextI18n")
    public void runSDcpp() {
        setupLogWindow();
        if (sd_thread != null) {
            // SD.cpp is launched or was finished, displaying the log
            mWindow.setStatusBarColor(Color.BLACK);  // prevents statusbar flash
            wrapperView.setVisibility(View.GONE);
            addScreenDimmer();
            if (sd_thread.process != null) {  // still running, prevent sleeping
                lockScreenOn();
            } else {  // process finished generation, trying to decode
                if (displayResultImageFile(sd_thread.outputImagePath, sd_thread.batchsize)) {
                    imageOutputView.setVisibility(View.VISIBLE);
                }
            }
            sd_thread.updateActivity((SDActivity) myActivity);
            closeButton.setOnClickListener(cancelGenerationListener);
            return;
        }
        nativeLibDir = new File(getApplicationInfo().nativeLibraryDir);

        // edittexts
        promptEditor = findViewById(R.id.stringprompt);
        setupEditText(promptEditor);
        promptEditor.addTextChangedListener(createTextWatcher());
        negativeEditor = findViewById(R.id.stringnegprompt);
        setupEditText(negativeEditor);
        optionsEditor = findViewById(R.id.stringopt);
        setupEditText(optionsEditor);
        t5xxlEditor = findViewById(R.id.stringt5xxl);
        setupEditText(t5xxlEditor);
        llmEditor = findViewById(R.id.stringllm);
        setupEditText(llmEditor);
        clip_lEditor = findViewById(R.id.stringclip_l);
        setupEditText(clip_lEditor);
        vaeEditor = findViewById(R.id.stringvae);
        setupEditText(vaeEditor);
        stepsEditor = findViewById(R.id.stringsteps);
        setupEditText(stepsEditor);
        seedEditor = findViewById(R.id.stringseed);
        setupEditText(seedEditor);
        widthEditor = findViewById(R.id.stringwidth);
        setupEditText(widthEditor);
        heightEditor = findViewById(R.id.stringheight);
        setupEditText(heightEditor);
        cfgscaleEditor = findViewById(R.id.stringcfgscale);
        setupEditText(cfgscaleEditor);

        // fills taesdModel, taesdXLModel, helperPath
        if (vm.cachedModelList == null) {
            vm.cachedModelList = new SDViewModel.ModelList();
            vm.cachedModelList.fileList = listExternalFiles(sdWorkPath);
        }

        // spinners
        Collections.sort(vm.cachedModelList.fileList);
        model_spinner = findViewById(R.id.model_spinner);
        ArrayAdapter<String> model_adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, vm.cachedModelList.fileList);
        model_adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        model_spinner.setAdapter(model_adapter);
        setupSpinner(model_spinner, SPINSEL_MODEL);
        sampler_spinner = findViewById(R.id.sampler_spinner);
        setupSpinner(sampler_spinner, SPINSEL_SAMPLER);
        scheduler_spinner = findViewById(R.id.scheduler_spinner);
        setupSpinner(scheduler_spinner, SPINSEL_SCHEDULER);
        ext_spinner = findViewById(R.id.ext_spinner);
        setupSpinner(ext_spinner, SPINSEL_EXTENSION);
        quant_spinner = findViewById(R.id.quant_spinner);
        setupSpinner(quant_spinner, SPINSEL_QUANTIZER);

        // animator setup
        LinearLayout animatedLayout = findViewById(R.id.details_animation);
        View detailsHeader = findViewById(R.id.details_header);
        View detailsFooter = findViewById(R.id.details_footer);
        View detailsArrow = findViewById(R.id.details_arrow);
        LinearLayout detailsWrapper = findViewById(R.id.details_wrapper);
        LinearLayout detailsLayout = findViewById(R.id.details_layout);
        TextView detailsCaption = findViewById(R.id.details_caption);
        if (vm.make_open) {
            ViewGroup.LayoutParams wlp = detailsWrapper.getLayoutParams();
            wlp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            detailsWrapper.setLayoutParams(wlp);
            detailsArrow.setRotation(0);
            detailsCaption.setText(getString(R.string.more_settings_opened));
        } else {
            detailsLayout.post(() -> {
                // measuring height of hidden settings layout
                // after the sizes of controls have been measured
                ViewGroup.LayoutParams lp = detailsLayout.getLayoutParams();
                detailsLayout.measure(
                        View.MeasureSpec.makeMeasureSpec(detailsLayout.getWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                lp.height = detailsLayout.getMeasuredHeight();
                detailsLayout.setLayoutParams(lp);
            });
        }
        View.OnClickListener detailsToggler = v -> {
            ViewGroup.LayoutParams wlp = detailsWrapper.getLayoutParams();
            ViewGroup.LayoutParams lp = detailsLayout.getLayoutParams();
            vm.make_open = wlp.height != ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.height = vm.make_open ? ViewGroup.LayoutParams.WRAP_CONTENT : detailsLayout.getHeight();
            detailsLayout.setLayoutParams(lp);
            TransitionManager.beginDelayedTransition(animatedLayout, new AutoTransition()
                    .setDuration(500).setInterpolator(new DecelerateInterpolator())
            );
            wlp.height = vm.make_open ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
            detailsWrapper.setLayoutParams(wlp);
            detailsArrow.setRotation(vm.make_open ? 0 : 270);
            detailsCaption.setText(getString(vm.make_open ? R.string.more_settings_opened : R.string.more_settings_closed));
        };
        detailsHeader.setOnClickListener(detailsToggler);
        detailsFooter.setOnClickListener(detailsToggler);

        // checkboxes
        taesdchecker = findViewById(R.id.taesdchecker);
        setupCheckBox(taesdchecker, true, taesdCheckListener);  // suggest by default
        taesdXLchecker = findViewById(R.id.taesdXLchecker);
        setupCheckBox(taesdXLchecker, true, taesdCheckListener);  // suggest by default
        embeddchecker = findViewById(R.id.embeddchecker);
        setupCheckBox(embeddchecker, false, onCheckedChangeListener);  // disable embeddings by default
        gpuchecker = findViewById(R.id.usegpu);
        setupCheckBox(gpuchecker, true, new GpuCheckListener());  // enable GPU by default
        vaetilingchecker = findViewById(R.id.vaetiling);
        setupCheckBox(vaetilingchecker, true, onCheckedChangeListener);  // enable by default to reduce memory
        convdirectchecker = findViewById(R.id.convdirect);
        setupCheckBox(convdirectchecker, true, onCheckedChangeListener);
        writeCmdlineChecker = findViewById(R.id.writecmdchecker);
        setupCheckBox(writeCmdlineChecker, true, onCheckedChangeListener);  // write command script by default
        CheckBox writeLogChecker = findViewById(R.id.writelogchecker);
        setupCheckBox(writeLogChecker, true, onCheckedChangeListener);  // save log by default

        // textviews
        {
            TextView loraPathView = findViewById(R.id.helperpath);
            String hp = vm.cachedModelList.helperPath;
            hp = hp.replaceFirst(Pattern.quote(sdWorkPath + File.separator), "");
            loraPathView.setText(hp);
            String s = vm.cachedModelList.taesdModel;  // filled by listFilesRecursively()
            if (!s.isEmpty()) {
                TextView taesdview = findViewById(R.id.taesdmodel);
                taesdview.setText(s.substring(s.lastIndexOf('/') + 1) + " " + getString(R.string.helper_path_txt));
            }
            s = vm.cachedModelList.taesdXLModel;  // filled by listFilesRecursively()
            if (!s.isEmpty()) {
                TextView taesdXLview = findViewById(R.id.taesdXLmodel);
                taesdXLview.setText(s.substring(s.lastIndexOf('/') + 1) + " " + getString(R.string.helper_path_txt));
            }
        }

        // buttons
        Button fileSelectButton = findViewById(R.id.fileSelectButton);
        fileSelectButton.setOnClickListener(new SDUIoptionsLoader());
        Button submitButton = findViewById(R.id.submitButton);
        submitButton.setOnClickListener(v -> {
            mWindow.setStatusBarColor(Color.BLACK);  // prevents statusbar flash
            wrapperView.setVisibility(View.GONE);
            vm.savePreferences();
            String prompt = promptEditor.getText().toString();
            if (prompt.isEmpty()) {
                prompt = "something";
            }
            String negative = negativeEditor.getText().toString();
            String localOutputImagePath = sdWorkPath + "/output" + (System.currentTimeMillis() / 1000L) + spinSel[SPINSEL_EXTENSION];
            String taesdoption = "";
            if (taesdchecker.isChecked()) {
                taesdoption = vm.cachedModelList.taesdModel;
            }
            if (taesdXLchecker.isChecked()) {
                taesdoption = vm.cachedModelList.taesdXLModel;
            }
            /* 0 */
            ArrayList<String> arguments = new ArrayList<>(Arrays.asList("",
                    /* 1 2 */           "-m", sdWorkPath + File.separator + spinSel[SPINSEL_MODEL],
                    /* 3 4 */           "-p", prompt,
                    /* 5 6 */           "-n", negative,
                    /* 7 8 */           "-o", localOutputImagePath,
                    /* 9 10 */          "--lora-model-dir", vm.cachedModelList.helperPath,
                    /* 11 12 */         "--embd-dir", embeddchecker.isChecked() ? vm.cachedModelList.helperPath : "",
                    /* 13 14 */         "--sampling-method", spinSel[SPINSEL_SAMPLER],
                    /* 15 16 */         "--taesd", taesdoption,
                    /* 17 18 */         "--cfg-scale", checkFloat(cfgscaleEditor.getText().toString(), "7.0"),
                    /* 19 20 */         "--seed", checkInt(seedEditor.getText().toString(), "-1"),
                    /* 21 22 */         "--steps", checkSteps(stepsEditor.getText().toString(), "25"),
                    /* 23 24 */         "--width", checkDimension(widthEditor.getText().toString(), "512"),
                    /* 25 26 */         "--height", checkDimension(heightEditor.getText().toString(), "512"),
                    /* 27 28 */         "--scheduler", spinSel[SPINSEL_SCHEDULER],
                    /* 29 */            "-v"
                    // "--mmap"  // --params-backend seems to work better
            ));
            // we can use arguments.add() even if overwriting an earlier argument, no problem for sd.cpp,
            // and we can overwrite earlier arguments by using optionsEditor's contents (at the end of list)
            libPath = nativeLibDir.toString();      // get openCL libs
            String tempFolderPath = "";
            String model = spinSel[SPINSEL_MODEL].toUpperCase();
            if (model.contains("NITROSD-REAL") ||
                    model.contains("DIFF-INSTRUCTSTAR")) {
                arguments.add("--timestep-shift");
                arguments.add(model.contains("NITRO") ? "250" : "400");
                arguments.add("--auto-fit");
                arguments.add("off");
            }
            if (vaetilingchecker.isChecked())
                arguments.add("--vae-tiling");
            if (convdirectchecker.isChecked()) {
                arguments.add("--diffusion-conv-direct");
                arguments.add("--vae-conv-direct");
            }
            if (!spinSel[SPINSEL_QUANTIZER].equals(DEFAULT_QUANTIZER)) {
                arguments.add("--type");
                arguments.add(spinSel[SPINSEL_QUANTIZER]);
            }
            if (model.contains("MINIT2I") || model.contains("ZIMAGE") || model.contains("FLUX")) {
                arguments.set(1, "--diffusion-model"); // replace "-m"
            }
            if (!gpuchecker.isChecked()) {
                sdFileName = SDlib;
            } else {
                String val = t5xxlEditor.getText().toString();
                if (!val.isEmpty()) {
                    arguments.add("--t5xxl");
                    arguments.add(sdWorkPath + File.separator + val);
                }
                val = vaeEditor.getText().toString();
                if (!val.isEmpty()) {
                    arguments.add("--vae");
                    arguments.add(sdWorkPath + File.separator + val);
                }
                val = llmEditor.getText().toString();
                if (!val.isEmpty()) {
                    arguments.add("--llm");
                    arguments.add(sdWorkPath + File.separator + val);
                }
                val = clip_lEditor.getText().toString();
                if (!val.isEmpty()) {
                    arguments.add("--clip_l");
                    arguments.add(sdWorkPath + File.separator + val);
                }
                sdFileName = SDlibopenCL;
                tempFolderPath = getApplicationContext().getCacheDir().getAbsolutePath();
                libPath += ":" + libVendorPath;
            }
            File file = new File(nativeLibDir, sdFileName);
            if (!(file.exists() && file.length() > 0)) {
                Toast.makeText(myActivity, sdFileName + " not found,\nplease rebuild this app", Toast.LENGTH_SHORT).show();
                setResult(RESULT_CANCELED);
                finish();
                return;
            }
            sdProgramPath = file.getAbsolutePath();
            arguments.set(0, sdProgramPath);
            String[] args = optionsEditor.getText().toString()
                    // trim*trim
                    .replaceAll("(^" + anySpace + "+)|(" + anySpace + "+$)", "")
                    // arg1 "arg2"  "arg3 with spaces"   ""
                    .split(anySpace + "+(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)");
            localOutputImagePath = fixManualOptions(args, sdWorkPath, spinSel, localOutputImagePath);
            int batchsize = 1;
            for (int i = 0; i < args.length - 1; i++) {
                if ("-b".equals(args[i]) || "--batch-count".equals(args[i])) {
                    try {
                        i++; // get next arg (batch count)
                        batchsize = max(Integer.parseInt(args[i]), 1);
                    } catch (NumberFormatException ex) {
                        batchsize = 1;
                    }
                    args[i] = Integer.toString(batchsize);
                }
            }
            if (!args[0].isEmpty()) arguments.addAll(Arrays.asList(args));
            if (writeCmdlineChecker.isChecked()) {
                try {
                    BufferedWriter writer = new BufferedWriter(new FileWriter(localOutputImagePath + ".sh"));
                    args = arguments.toArray(args).clone();  // always expanded
                    if (libPath.contains(libVendorPath)) {
                        args[0] = "LD_LIBRARY_PATH=" + libVendorPath + " sd-cli";
                    } else {
                        args[0] = "sd";
                    }
                    args[4] = "\"" + args[4]
                            .replace("\\", "\\\\")
                            .replace("\"", "\\\"")
                            + "\"";  // prompt
                    args[6] = "\"" + args[6]
                            .replace("\\", "\\\\")
                            .replace("\"", "\\\"")
                            + "\"";  // negative prompt
                    args[8] = "output" + spinSel[SPINSEL_EXTENSION];
                    args[10] = "\"" + args[10] + "\"";
                    args[12] = "\"" + args[12] + "\"";
                    args[16] = "\"" + args[16] + "\"";
                    String cmdline = String.join(" ", args);
                    cmdline = cmdline.replaceAll("\\s+(?=-(?!\\d))", " \\\\\n\t");
                    // adding some pseudo args as extra info for later file usage in parseShellScript()
                    cmdline = cmdline.concat(" \n exit # --script ends here--");
                    cmdline = cmdline.concat("\n\t--ext \"" + ext_spinner.getSelectedItem() + "\"");
                    cmdline = cmdline.concat(taesdchecker.isChecked() ? "\n\t--use-taesd" : "\n\t--no-taesd");
                    cmdline = cmdline.concat(taesdXLchecker.isChecked() ? "\n\t--use-taesdXL" : "\n\t--no-taesdXL");
                    cmdline = cmdline.concat(convdirectchecker.isChecked() ? "" : "\n\t--no-conv-direct");
                    cmdline = cmdline.concat(vaetilingchecker.isChecked() ? "" : "\n\t--no-vae-tiling");
                    cmdline = cmdline.concat(embeddchecker.isChecked() ? "" : "\n\t--no-embeddings");
                    cmdline = cmdline.concat("\n\t--extra-options \"" + optionsEditor.getText().toString()) + "\"";
                    writer.write(cmdline);
                    writer.close();
                } catch (IOException e) {
                    Toast.makeText(myActivity, "Error writing cmdfile", Toast.LENGTH_SHORT).show();
                }
            }
            if (sd_thread != null) {
                try {
                    sd_thread.processDestroy();
                } catch (Exception ignored) {
                }
            }
            sd_thread = new sdIOThread((SDActivity) myActivity, arguments, sdWorkPath, libPath, tempFolderPath, localOutputImagePath, batchsize);
            sd_thread.start();

            ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(rootLayout.getWindowToken(), 0);
            closeButton.setOnClickListener(cancelGenerationListener);

            vm.clearModelList();
        });

        TextView spm = findViewById(R.id.stringpromptmsg);
        spm.setOnLongClickListener(v -> {
            AppCompatDelegate acd = getDelegate();
            acd.setLocalNightMode(acd.getLocalNightMode() == AppCompatDelegate.MODE_NIGHT_YES ?
                    AppCompatDelegate.MODE_NIGHT_NO :
                    AppCompatDelegate.MODE_NIGHT_YES
            );
            return true;
        });

//      /* uncomment this line for testing
        // overriding user choices when it's impossible to use old settings
        if (vm.cachedModelList.fileList.isEmpty()) {
            submitButton.setEnabled(false);
            vm.cachedModelList.fileList.add("At first copy SD model file to this device.");
            model_adapter.notifyDataSetChanged();
        }
        boolean canUseOpenCL = false;
        if (checkOpenCLdriver()) {
            final String[] libs = nativeLibDir.list();
            if (libs != null) {
                for (String lib : libs) {
                    if (lib.equals(SDlibopenCL)) {
                        canUseOpenCL = true;
                        break;
                    }
                }
            }
        }
        if (vm.cachedModelList.taesdModel.isEmpty()) {
            // override user choice if Taesd is not available anymore
            taesdchecker.setChecked(false);  // off state does not affect anything
            taesdchecker.setEnabled(false);
        }
        if (vm.cachedModelList.taesdXLModel.isEmpty()) {
            // override user choice if TaesdXL is not available anymore
            taesdXLchecker.setChecked(false);  // off state does not affect anything
            taesdXLchecker.setEnabled(false);
        }
        if (vm.cachedModelList.helperPath.isEmpty()) {
            embeddchecker.setChecked(false);  // off state does not affect anything
            embeddchecker.setEnabled(false);
        }
        if (!canUseOpenCL) {
            if (gpuchecker.isChecked())        // off state affects quantizaton, therefore
                gpuchecker.setChecked(false);  // skipping unneccessary switching
            gpuchecker.setEnabled(false);
        }
        //*/
    }

    @NonNull
    private Bitmap rotateBitmap(Bitmap source, @SuppressWarnings("SameParameterValue") float angle) {
        Matrix matrix = new Matrix();
        matrix.postRotate(angle);
        return Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
    }

    private boolean displayResultImageFile(@NonNull String imgPath, int batchsize) {
        Bitmap myBitmap = vm.getBitmap();
        if (myBitmap == null) {
            File imgFile = getSdcppImageFile(imgPath, batchsize, myActivity, getResources().getStringArray(R.array.image_extension_entries));
            if (imgFile.exists()) {
                myBitmap = BitmapFactory.decodeFile(imgFile.getAbsolutePath());
                vm.setBitmap(myBitmap);
            }
            if (myBitmap == null) {
                Toast.makeText(myActivity, "Cannot decode image: " + imgFile.getName(), Toast.LENGTH_SHORT).show();
                return false;
            }
        }
        int bh = myBitmap.getHeight();
        int bw = myBitmap.getWidth();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int dh = dm.heightPixels;
        int dw = dm.widthPixels;
        boolean verticalImage = bh >= bw;
        boolean verticalScreen = dh >= dw;
        if (bh != bw && dh != dw && verticalImage != verticalScreen) {
            myBitmap = rotateBitmap(myBitmap, verticalImage ? 270 : 90);
        }
        imageOutputView.setImageBitmap(myBitmap);
        return true;
    }

    @NonNull
    private static File getSdcppImageFile(final @NonNull String pathname, final int batchsize, final @NonNull Context ctx, final @NonNull String[] extList) {
        // tries to find the real image produced by sd.cpp:

        // old versions (Windows style):
        // dir/            .png         .png           _2.png
        // dir/name        name.png     name.png       name_2.png
        // dir/name.       name..png    name..png      name._2.png
        // dir/name.png    name.png     name.png       name_2.png
        // dir/.           ..png        ..png          ._2.png
        // dir/.name       .name.png    .name.png      .name_2.png
        // dir/.name.      .name..png   .name..png     .name._2.png
        // dir/.name.png   .name.png    .name.png      .name_2.png
        // dir/.png        .png         .png           _2.png
        // dir/.jpg        .jpg         .jpg           _2.jpg

        // new versions use std::filesystem (Unix style):
        // dir/            FAIL         _0.png         _1.png
        // dir/name        name.png     name_0.png     name_1.png
        // dir/name.       name..png    name._0.png    name._1.png
        // dir/name.png    name.png     name_0.png     name_1.png
        // dir/.           ..png        ._0.ong        ._1.png
        // dir/.name       .name.png    .name_0.png    .name_1.png
        // dir/.name.      .name..png   .name._0.png   .name._1.png
        // dir/.name.png   .name.png    .name_0.png    .name_1.png
        // dir/.png        .png.png     .png_0.png     .png_1.png
        // dir/.jpg        .jpg.png     .jpg_0.png     .jpg_1.png

        // using Unix style
        File file = new File(pathname);
        final String filename = pathname.endsWith(File.separator) ? "" : file.getName();
        int dot = filename.lastIndexOf(".");
        if (dot == 0) dot = -1;  // hidden file
        String name = dot >= 0 ? filename.substring(0, dot) : filename;
        String ext = dot >= 0 ? filename.substring(dot) : "";
        boolean ei = true;
        for (String e : extList) {
            if (ext.equals(e)) {
                ei = false;
                break;
            }
        }
        if (ei) {
            name += ext;
            ext = ".png";
        }
        try {
            File parent = pathname.endsWith(File.separator) ? file : Objects.requireNonNull(file.getParentFile());
            if (batchsize > 1) {
                // returns 1st name...extension match, e,g, outputX_0.png
                // (file names like outputX_%03d are not yet supported)
                name += "_";
                int minLen = name.length() + ext.length() + 1;  // name_N.ext
                for (File f : Objects.requireNonNull(parent.listFiles())) {
                    String n = f.getName();
                    if (n.length() >= minLen && n.endsWith(ext) && n.startsWith(name)) {
                        file = f.getAbsoluteFile();
                        break;
                    }
                }
            } else {  // batchsize = 1
                file = new File(parent + File.separator + name + ext);
            }
            if (!file.exists()) {
                file = new File(pathname);  // a fallback for Windows-styled "/.jpg" name, used in older sd.cpp
            }
        } catch (Exception ignored) {
            Toast.makeText(ctx, "Error reading folder", Toast.LENGTH_SHORT).show();
        }
        //Toast.makeText(ctx, file.getName(), Toast.LENGTH_SHORT).show();
        return file;
    }

    public void subFinished(int exitcode, final String msg) {
        runOnUiThread(() -> {
            final sdIOThread thread = sd_thread;  // creating a local copy to avoid race condition
            if(thread != null) {  // when subFinished() is called from sdIOThread constructor, sd_thread field should still be null
                if (vm.getPrefBoolean(SDViewModel.prefsKeyLog, true)) {
                    StringBuilder sb = new StringBuilder();
                    for (String line : thread.outputArrayList)
                        sb.append(line).append("\n");
                    String alllog = sb.toString();
                    try {
                        BufferedWriter writer = new BufferedWriter(new FileWriter(thread.outputImagePath + ".log.txt"));
                        writer.write(alllog);
                        writer.close();
                    } catch (IOException e) {
                        Toast.makeText(myActivity, "Error writing logfile", Toast.LENGTH_SHORT).show();
                    }
                }
                if (exitcode == 0) {
                    if (displayResultImageFile(thread.outputImagePath, thread.batchsize)) {
                        imageOutputView.setVisibility(View.VISIBLE);
                        Toast.makeText(myActivity, msg, Toast.LENGTH_LONG).show();  // success, display time
                    }
                    return;
                }
            }
            // exitcode, image
            // <0,       ?     msg = cancelled / exception
            // >0        ?     exit code
            // 0,        +     msg = time (handled above)
            // 0,        -     no valid image (handled in displayResultImageFile)
            String errMsg = (exitcode < 0) ? msg  // error or interrupt
                    : (exitcode == 132 /* 128+SIGILL*/) ? "SD process failed with SIGILL exception: a different CPU is needed"
                    : "SD process failed with code: " + exitcode;
            Toast.makeText(myActivity, errMsg, Toast.LENGTH_LONG).show();
        });
    }

    private static final int FULLSCREEN_FLAGS_MASK =
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN;

    private static final int EDGE_TO_EDGE_FLAGS = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;

    private static final int FULLSCREEN_INSETS_MASK = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ?
            WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars() : 0;

    private void hideDecor(Window w, boolean h) {
        if (isFinishing() || isDestroyed()) {
            return;  // calling a detached Window will crash
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {  // Android 11+
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                if (h) {  // hiding bars
                    c.hide(FULLSCREEN_INSETS_MASK);
                } else {  // displaying bars
                    c.show(FULLSCREEN_INSETS_MASK);
                }
            }
        } else {  // Android 5...10
            int f = mDecor.getSystemUiVisibility() | EDGE_TO_EDGE_FLAGS;
            mDecor.setSystemUiVisibility(f);  // temporarily disabling layout recalculations
            if (h) {
                mDecor.setSystemUiVisibility(f |= FULLSCREEN_FLAGS_MASK);  // hidibg bars
            } else {
                mDecor.setSystemUiVisibility(f &= ~FULLSCREEN_FLAGS_MASK);  // displaying bars
            }
            mDecor.setSystemUiVisibility(f & ~EDGE_TO_EDGE_FLAGS);  // recalculating layout
        }
    }

    public void lockScreenOn() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;  // calling a detached Window will crash
            }
            mWindow.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            WindowManager.LayoutParams lp = mWindow.getAttributes();
            lp.screenBrightness = 0.0f;
            mWindow.setAttributes(lp);
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    public void addScreenDimmer() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;  // calling a detached Window will crash
            }
            // dimming windows
            mWindow.setStatusBarColor(Color.BLACK);
            mWindow.setNavigationBarColor(Color.BLACK);
            mWindow.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            // adjusting color of statusbar text
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {  // 11+
                WindowInsetsController c = mWindow.getInsetsController();
                if (c != null) {
                    c.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                }
            } else {  // 6...10
                mDecor.setSystemUiVisibility(mDecor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
            // buttons setup
            coverView.setAlpha(0.0f);
            closeButton.setVisibility(View.VISIBLE);
            GestureDetector gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                    boolean v = closeButton.getVisibility() == View.VISIBLE;
                    coverView.setAlpha(v ? 1.0f : 0.0f);
                    closeButton.setVisibility(v ? View.GONE : View.VISIBLE);
                    return true;
                }

                @Override
                public boolean onDoubleTap(@NonNull MotionEvent e) {
                    boolean v = closeButton.getVisibility() == View.VISIBLE;
                    closeButton.setVisibility(v ? View.GONE : View.VISIBLE);
                    hideDecor(mWindow, v);
                    return true;
                }

                public boolean onFling(MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY) {
                    if (e1 == null) return false;
                    float dX = e2.getX() - e1.getX();
                    float dY = e1.getY() - e2.getY();
                    if (Math.abs(dX) > Math.abs(dY)) {
                        if (dX > 0) {
                            lockScreenOn();                      // right swipe
                        } else {
                            restoreScreenBrightness();           // left swipe
                        }                                        // Up-/Down Swipe is needed for LOG view
                        return true;
                    }
                    return false;
                }
            });
            coverView.setOnTouchListener((View v, MotionEvent e) -> {
                gestureDetector.onTouchEvent(e);
                return sdLogView.dispatchTouchEvent(e);
            });
            coverView.setVisibility(View.VISIBLE);
        });
    }

    public void restoreScreenBrightness() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;  // calling a detached Window will crash
            }
            mWindow.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            WindowManager.LayoutParams lp = mWindow.getAttributes();
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            mWindow.setAttributes(lp);
        });
    }

    public void updateLogView() {
        runOnUiThread(() -> {
// Synchronization takes ~8 times more microseconds (300 => 2400 per output line)
// and needed only if ConcurrentModificationException
// or IndexOutOfBoundsException exceptions occur.
// They should not happen because stdout read cycle
// waits for readline() and logList has enough time to copy values
// before outputArrayList changes
//            synchronized (sd_thread.outputArrayList) {
            int countA = logList.size();
            int countL = sd_thread.outputArrayList.size();
            boolean doUpdate = false;
            if (countA != 0 && countL >= countA) {
                int lastA = countA - 1;
                String line = sd_thread.outputArrayList.get(lastA);
                if (!line.equals(logList.get(lastA))) {
                    logList.set(lastA, line);
                    doUpdate = true;
                }
            }
            if (countL > countA) {
                for (int lastA = countA; lastA < countL; lastA++)
                    logList.add(sd_thread.outputArrayList.get(lastA));
                doUpdate = true;
            }
            if (doUpdate) {
                arrayAdapter.notifyDataSetChanged();
                sdLogView.setSelection(countL - 1);
            }
//            }  // synchronized
        });
    }

    private String checkDimension(String input, @SuppressWarnings("SameParameterValue") String def) {
        input = input.replaceAll(anySpace, "");
        if (!input.isEmpty()) {
            try {
                int number = Integer.parseInt(input);
                int rounded = (number + 63) / 64 * 64;            // round up for 64
                def = Integer.toString(rounded);
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private String checkSteps(String input, @SuppressWarnings("SameParameterValue") String def) {
        input = input.replaceAll(anySpace, "");
        if (!input.isEmpty()) {
            try {
                int number = Integer.parseInt(input);
                if (number > 0)
                    return input;
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private String checkInt(String input, @SuppressWarnings("SameParameterValue") String def) {
        input = input.replaceAll(anySpace, "");
        if (!input.isEmpty()) {
            try {
                Integer.parseInt(input);
                return input;
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private String checkFloat(String input, @SuppressWarnings("SameParameterValue") String def) {
        input = input.replaceAll(anySpace, "");
        if (!input.isEmpty()) {
            try {
                Float.parseFloat(input);
                return input;
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    @NonNull
    private List<String> listExternalFiles(String storagePath) {
        vm.cachedModelList.taesdModel = vm.cachedModelList.taesdXLModel = vm.cachedModelList.helperPath = "";
        List<String> fileList = new ArrayList<>();
        File storageRoot = new File(storagePath);
        if (storageRoot.exists() && storageRoot.canRead()) {
            listFilesRecursively(storageRoot, fileList);
        }
        return fileList;
    }

    private void listFilesRecursively(File directory, List<String> fileList) {
        try {
            File[] files = directory.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isDirectory()) {
                        listFilesRecursively(file, fileList);
                    } else {
                        String fileName = file.getName();
                        if (fileName.endsWith(".ckpt") ||
                                fileName.endsWith(".gguf") ||
                                fileName.endsWith(".pth") ||
                                fileName.endsWith(".safetensors")) {
                            if (fileName.contains("taesdxl")) {
                                vm.cachedModelList.taesdXLModel = file.getAbsolutePath();
                            } else {
                                if (fileName.contains("taesd")) {
                                    vm.cachedModelList.taesdModel = file.getAbsolutePath();
                                } else if (fileName.contains("lora")) {
                                    vm.cachedModelList.helperPath = file.getParent();      // for LoRA and taesd etc
                                } else {
                                    if (file.length() > (500 * 1024 * 1024)) {
                                        fileList.add(file.getAbsolutePath().substring(sdWorkPath.length() + 1));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (
                SecurityException ignored) {
        }
    }

    private boolean checkOpenCLdriver() {
        File file = new File(nativeLibDir, ChklibopenCL);
        if (!(file.exists() && file.length() > 0)) {
            // no autodetection library found, allow to select
            // OpenCL SD.cpp version manually if present
            return true;
        } else {
            boolean result = false;
            try {
                Process process;
                ProcessBuilder processBuilder = new ProcessBuilder(
                        new ArrayList<>(Collections.singletonList(file.getAbsolutePath())));
                Map<String, String> environment = processBuilder.environment();
                environment.put("LD_LIBRARY_PATH", libVendorPath);
                processBuilder.redirectErrorStream(true);
                process = processBuilder.start();
                result = process.waitFor() == 0;
            } catch (Exception ignored) {
            }
            return result;
        }
    }

    final public void processInfo(String info) {
        final Process process = (sd_thread == null) ? null : sd_thread.process;
        if (process != null)
            runOnUiThread(() -> Toast.makeText(myActivity, info + "\n" + process, Toast.LENGTH_SHORT).show());
    }


    // pairs id-key, should correspond SDViewModel.prefsKey*
    final private static Map<Integer, String> prefsMap = new HashMap<>();

    static {
        // edittexts
        prefsMap.put(R.id.stringprompt, SDViewModel.prefsKeyPrompt);
        prefsMap.put(R.id.stringnegprompt, SDViewModel.prefsKeyNegPrompt);
        prefsMap.put(R.id.stringopt, SDViewModel.prefsKeyOptions);
        prefsMap.put(R.id.stringt5xxl, SDViewModel.prefsKeyT5xxl);
        prefsMap.put(R.id.stringllm, SDViewModel.prefsKeyLlm);
        prefsMap.put(R.id.stringclip_l, SDViewModel.prefsKeyClip_l);
        prefsMap.put(R.id.stringvae, SDViewModel.prefsKeyVae);
        prefsMap.put(R.id.stringsteps, SDViewModel.prefsKeySteps);
        prefsMap.put(R.id.stringseed, SDViewModel.prefsKeySeed);
        prefsMap.put(R.id.stringwidth, SDViewModel.prefsKeyWidth);
        prefsMap.put(R.id.stringheight, SDViewModel.prefsKeyHeight);
        prefsMap.put(R.id.stringcfgscale, SDViewModel.prefsKeyCfgScale);

        // checkboxes
        prefsMap.put(R.id.usegpu, SDViewModel.prefsKeyGpu);
        prefsMap.put(R.id.embeddchecker, SDViewModel.prefsKeyEmbed);
        prefsMap.put(R.id.taesdchecker, SDViewModel.prefsKeyTaesd);
        prefsMap.put(R.id.taesdXLchecker, SDViewModel.prefsKeyTaesdXL);
        prefsMap.put(R.id.writecmdchecker, SDViewModel.prefsKeyCmd);
        prefsMap.put(R.id.writelogchecker, SDViewModel.prefsKeyLog);
        prefsMap.put(R.id.vaetiling, SDViewModel.prefsKeyVaeTiling);
        prefsMap.put(R.id.convdirect, SDViewModel.prefsKeyConvDirect);

        // spinners
        prefsMap.put(R.id.model_spinner, SDViewModel.prefsKeyModel);
        prefsMap.put(R.id.sampler_spinner, SDViewModel.prefsKeySampler);
        prefsMap.put(R.id.scheduler_spinner, SDViewModel.prefsKeyScheduler);
        prefsMap.put(R.id.ext_spinner, SDViewModel.prefsKeyExt);
        prefsMap.put(R.id.quant_spinner, SDViewModel.prefsKeyQuant);
    }

    TextWatcher createTextWatcher() {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                if (editable.toString().contains("<lora:")) {
                    // here some lazy checks:
                    if (editable.toString().toUpperCase().contains("LCM") || editable.toString().toUpperCase().contains("VEGA")) {
                        selectSpinnerString(sampler_spinner, SAMPLER_LCM);
                    }
                }
            }
        };
    }

    final private AdapterView.OnItemSelectedListener spinnerListener = new AdapterView.OnItemSelectedListener() {
        @Override
        public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            if (parent.getId() == R.id.model_spinner) {
                String model = (spinSel[SPINSEL_MODEL] = vm.cachedModelList.fileList.get(position))
                        .toUpperCase();
                // here follow some lazy checks for easy defaults - just for the moment
                boolean isSDXS = model.contains("SDXS");
                boolean isSTAR = model.contains("STAR");
                boolean isNITRO = model.contains("NITRO");
                if (isSDXS || isSTAR || isNITRO) {
                    updEditAndPref(stepsEditor, "1");
                    updEditAndPref(cfgscaleEditor, "1");
                    selectSpinnerString(scheduler_spinner,
                            isSDXS ? SCHEDULER_DISCRETE : SCHEDULER_SGM_UNIFORM);
                }
                if (isSDXS) {
                    taesdXLchecker.setChecked(false);  // off state doesn't affect others
                    taesdchecker.setChecked(false);
                } else if (isSTAR || isNITRO
                        || model.contains("XL")
                        || model.contains("SSD")
                        || model.contains("VEGA")) {
                    if (!vm.cachedModelList.taesdXLModel.isEmpty()) {
                        taesdXLchecker.setChecked(true);
                    }
                }
            } else if (parent.getId() == R.id.sampler_spinner) {
                if ((spinSel[SPINSEL_SAMPLER] = sampler_spinner.getSelectedItem().toString())
                        .contains("lcm")) {
                    updEditAndPref(stepsEditor, "4");
                    updEditAndPref(cfgscaleEditor, "1");
                }
            } else if (parent.getId() == R.id.scheduler_spinner) {
                spinSel[SPINSEL_SCHEDULER] = scheduler_spinner.getSelectedItem().toString();
            } else if (parent.getId() == R.id.ext_spinner) {
                spinSel[SPINSEL_EXTENSION] = ext_spinner.getSelectedItem().toString();
            } else if (parent.getId() == R.id.quant_spinner) {
                spinSel[SPINSEL_QUANTIZER] = quant_spinner.getSelectedItem().toString();
            }
            String key = prefsMap.get(parent.getId());
            if (key != null) {
                vm.setPrefString(key, parent.getSelectedItem().toString());  // spinner item cannot be null when selected
            }
        }

        @Override
        public void onNothingSelected(AdapterView<?> parent) {
        }
    };

    private static void selectSpinnerString(@NonNull Spinner spinner, @NonNull String val) {
        // selects position 0 when string is absent
        // ArrayAdapter<String> is checked during Spinner initialization and is safe:
        // incompatible types (Integer / SpannedString) will not throw exception,
        // (but item will not be found)
        //noinspection unchecked
        spinner.setSelection(max(0, ((ArrayAdapter<String>) spinner.getAdapter()).getPosition(val)));
    }

    private void setupSpinner(@NonNull Spinner spinner, int spinSelIndex) {
        String key = prefsMap.get(spinner.getId());
        if (key == null) {
            // id-key pair must be defined in prefsMap
            Toast.makeText(myActivity, "No key for " + getResources().getResourceEntryName(spinner.getId()), Toast.LENGTH_LONG).show();
            return;
        }
        // checking that Spinner has String-only items
        // other types will not be found by value
        SpinnerAdapter a = spinner.getAdapter();
        boolean v = a != null;
        if (v) {
            int m = a.getCount();
            for (int i = 0; i < m; i++) {
                if (!(spinner.getItemAtPosition(i) instanceof String)) {
                    v = false;
                    break;
                }
            }
        }
        if (v) {
            Object item = spinner.getSelectedItem();
            String to = item == null ? "" : item.toString();
            String tn = vm.getPrefString(key, to);
            if (!tn.equals(to)) {
                selectSpinnerString(spinner, tn);
            }
            // Setting a listener after selection was completed to not modify other settings.
            // The spinner listener will be called after repaint, therefore delaying for 1 screen frame
            spinner.post(() -> Choreographer.getInstance().postFrameCallback(frameTimeNanos -> spinner.post(() -> spinner.setOnItemSelectedListener(spinnerListener))));
            // initializing the selected value in spinner selection cache manually
            spinSel[spinSelIndex] = tn;
        } else {
            Toast.makeText(myActivity, "Error: " + myActivity.getResources().getResourceEntryName(spinner.getId()) + " has non-<String> items or is empty", Toast.LENGTH_LONG).show();
        }
    }

    private class DefCheckListener implements CompoundButton.OnCheckedChangeListener {
        @Override
        public void onCheckedChanged(CompoundButton compoundButton, boolean checked) {
            String key = prefsMap.get(compoundButton.getId());
            if (key != null)  // known CheckBox
                vm.setPrefBoolean(key, checked);
        }
    }

    final private DefCheckListener onCheckedChangeListener = new DefCheckListener();

    final private class TaesdCheckListener extends DefCheckListener implements CompoundButton.OnCheckedChangeListener {
        @Override
        public void onCheckedChanged(CompoundButton compoundButton, boolean checked) {
            if (checked)
                (compoundButton.getId() == R.id.taesdXLchecker ? taesdchecker : taesdXLchecker).setChecked(false);
            super.onCheckedChanged(compoundButton, checked);
        }
    }

    final private TaesdCheckListener taesdCheckListener = new TaesdCheckListener();

    final private class GpuCheckListener extends DefCheckListener implements CompoundButton.OnCheckedChangeListener {
        @Override
        public void onCheckedChanged(CompoundButton compoundButton, boolean checked) {
            vaetilingchecker.setChecked(!checked);  // currently not for openCL
            convdirectchecker.setChecked(checked);
            String model = spinSel[SPINSEL_MODEL].toUpperCase();
            if (gpuchecker.isChecked()) {
                selectSpinnerString(quant_spinner, "default");
                //selectSpinnerString(quant_spinner,
                //        model.contains("SDXS") ? "f16" : "q4_0");
            } else {  // cpu,
                // for some budget devices with low RAM and NO usable openCL drivers:
                if (model.contains("SSD")) {
                    selectSpinnerString(quant_spinner, "q8_0");
                } else if (model.contains("XL")) {
                    if (!model.contains("GGUF")) {
                        selectSpinnerString(quant_spinner, "q8_0");
                    } // else keep as GGUF is
                } else if (model.contains("NITROSD-REAL") ||
                        model.contains("DIFF-INSTRUCTSTAR")) {
                    selectSpinnerString(quant_spinner, "q4_0");
                }
            }
            super.onCheckedChanged(compoundButton, checked);  // save state in preferences
        }
    }

    private void setupCheckBox(CheckBox checkBox, boolean initValue, CompoundButton.OnCheckedChangeListener listener) {
        String key = prefsMap.get(checkBox.getId());
        if (key == null) {
            // id-key pair must be defined in prefsMap
            Toast.makeText(myActivity, "No key for " + getResources().getResourceEntryName(checkBox.getId()), Toast.LENGTH_LONG).show();
            return;
        }
        boolean current = checkBox.isChecked();
        boolean needed = vm.prefKeyExist(key) ? vm.getPrefBoolean(key, current) : initValue;
        if (current != needed) {
            checkBox.setChecked(needed);
        }
        // Setting a listener after a switching to not modify other settings.
        // Delaying for 1 screen frame to make sure that the switching was completed
        checkBox.post(() -> Choreographer.getInstance().postFrameCallback(frameTimeNanos -> checkBox.post(() -> checkBox.setOnCheckedChangeListener(listener))));
    }

    @Override
    protected void onPause() {
        super.onPause();
        //processInfo("onPause");

        // saving content with editFocusListener
        View v = getCurrentFocus();
        if (v != null && prefsMap.get(v.getId()) != null)  // known EditText
            v.clearFocus();
        vm.savePreferences();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupEditText(EditText editText) {
        String key = prefsMap.get(editText.getId());
        if (key == null) {
            // id-key pair must be defined in prefsMap
            Toast.makeText(myActivity, "No key for " + getResources().getResourceEntryName(editText.getId()), Toast.LENGTH_LONG).show();
            return;
        }
        String to = editText.getText().toString();
        String tn = vm.getPrefString(key, to);
        if (!tn.equals(to)) {
            editText.setText(tn);
        }
        editText.setOnFocusChangeListener(editFocusListener);
        // EditText absolute and relative drawable arrays are the different sets, are not synchronized in onCreate() yet
        // and, depending on LTR/RTL layout direction, one of them can return array of nulls.
        // It's possible to make 1 frame delay to wait for layout as for spinners, but it's faster to check both arrays
        Drawable[] ed = editText.getCompoundDrawables();
        Drawable[] edr = editText.getCompoundDrawablesRelative();
        if (ed[2] != null || edr[2] != null || ed[0] != null || edr[0] != null) {  // using onTouchListener only when EditText has right / left buttons
            editText.setOnTouchListener(new EditTouchListener((SDActivity) myActivity, editText));
        }
    }

    final private View.OnFocusChangeListener editFocusListener = (v, hasFocus) -> {
        if (!hasFocus) {
            String key = prefsMap.get(v.getId());
            if (key != null)  // known EditText
                vm.setPrefString(key, ((EditText) v).getText().toString());
        }
    };

    protected void updEditAndPref(@NonNull EditText edit, @NonNull String text) {
        // setting EditText and saving to preferences
        edit.setText(text);
        String key = prefsMap.get(edit.getId());
        if (key != null) {
            vm.setPrefString(key, text);
        }
    }

    protected void updCheckBoxAndPref(@NonNull CheckBox checkBox, boolean checked) {
        checkBox.setChecked(checked);
        String key = prefsMap.get(checkBox.getId());
        if (key != null) {
            vm.setPrefBoolean(key, checked);
        }
    }

    protected void updSpinnerCheckBoxAndPref(@NonNull Spinner spinner, @NonNull String selected) {
        selectSpinnerString(spinner, selected);
        String key = prefsMap.get(spinner.getId());
        if (key != null) {
            vm.setPrefString(key, selected);
        }
    }

    private final static class EditTouchListener implements View.OnTouchListener {
        final GestureDetector clickDetector;

        EditTouchListener(@NonNull SDActivity myActivity, @NonNull EditText v) {
            clickDetector = new GestureDetector(myActivity, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onSingleTapConfirmed(@NonNull MotionEvent event) {
                    Drawable[] ed = v.getCompoundDrawables();
                    if (ed[2] != null) {
                        // right side button
                        if (event.getX() >= (v.getWidth() - v.getCompoundPaddingEnd() + v.getCompoundDrawablePadding())) {
                            myActivity.updEditAndPref(v, "");
                            v.performClick();
                            return true;
                        } else {
                            if (ed[0] != null) {
                                // left side button
                                if (event.getX() <= (v.getCompoundPaddingStart() - v.getCompoundDrawablePadding())) {
                                    FileSelector.actionForFileSelector actionToBeExecuted = new action(myActivity, v, myActivity.sdWorkPath.length() + 1);
                                    FileSelector fsel = new FileSelector(myActivity, -1, ".safetensors|.gguf", "");
                                    fsel.recursiveFolderBrowser(new File(myActivity.sdWorkPath), actionToBeExecuted);
                                    v.performClick();
                                    return true;
                                }
                            }
                        }
                    }
                    return false;
                }
            });
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouch(View v, MotionEvent event) {
            return clickDetector.onTouchEvent(event);
        }
    }

    public static class action implements FileSelector.actionForFileSelector {
        private final SDActivity myActivity;
        private final EditText editText;
        private final int substr_begin;

        public void actOn(File selectedItem) {
            if (selectedItem != null) {
                // entries of this editText are shortened
                myActivity.updEditAndPref(editText, selectedItem.getAbsolutePath().substring(substr_begin));
            }
        }

        public action(SDActivity activity, EditText editText, int substr_begin) {
            this.myActivity = activity;
            this.editText = editText;
            this.substr_begin = substr_begin;
        }
    }

    private static String fixManualOptions(final String[] o, final String wp, final String[] spinSel, final String loip_init) {
        // optionally fixes errors in manual arguments
        // returns corrected "--output" option if present
        // if 1st argument is "---", skips filering, but still detects "--output" option
        String out = loip_init;
        boolean parse = true;
        if ("---".equals(o[0])) {  // disable parsing
            o[0] = "-v";
            parse = false;
        }
        if (parse) {
            // handling single arguments
            for (int i = 0; i < o.length; i++) {
                String ca = o[i];
                if (ca.startsWith("\"") && ca.endsWith("\"")) {
                    o[i] = ca.substring(1, ca.length() - 1);  // all arguments must be passed unquoted
                }
            }
        }
        // handling pairs of arguments
        for (int i = 0; i < o.length - 1; i++) {
            String ca = o[i];
            // always parsing --output for command script and log
            if ("-o".equals(ca) || "--output".equals(ca)) {
                ca = o[++i];  // i == next
                if (ca.startsWith("/")) {  // user is using a full pathname, he knows what he is doing
                    out = ca;
                } else {  // optionally shielding a filename
                    if (parse) {
                        o[i] = ca = ca.replaceAll("[^a-zA-Z0-9._-]", "_") + spinSel[SPINSEL_EXTENSION];
                    }
                    out = wp + "/" + ca;
                }
/*
            } else if (parse) {  // everything else is optionally passed as is
                switch (ca) {
                    case "-b":  // example fix
                    case "--batch-count": {
                        ca = o[++i];  // i == next
                        int batchsize;
                        try {
                            batchsize = max(Integer.parseInt(ca), 1);  // i == next
                        } catch (NumberFormatException ex) {
                            batchsize = 1;
                        }
                        o[i] = Integer.toString(batchsize);
                        break;
                    }
                }
//*/
            }
        }
        return out;
    }

}
