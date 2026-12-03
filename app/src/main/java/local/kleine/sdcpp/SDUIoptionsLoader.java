package local.kleine.sdcpp;

import android.os.Build;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.annotation.NonNull;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class SDUIoptionsLoader implements View.OnClickListener {
    final private static int MAXSCRIPTFILESIZE = 2048;
    private SDActivity sda;
    private String usedfileextensions;

    private final String logFileExt = "\\.sh$";

    final private static Map<String, Integer> optionsUIIdMap = new HashMap<>();

    static {
        //-- real options of sd.cpp --
        optionsUIIdMap.put("-p", R.id.stringprompt);
        optionsUIIdMap.put("-n", R.id.stringnegprompt);
        optionsUIIdMap.put("-m", R.id.model_spinner);
        optionsUIIdMap.put("--steps", R.id.stringsteps);
        optionsUIIdMap.put("--seed", R.id.stringseed);
        optionsUIIdMap.put("--cfg-scale", R.id.stringcfgscale);
        optionsUIIdMap.put("--width", R.id.stringwidth);
        optionsUIIdMap.put("--height", R.id.stringheight);
        optionsUIIdMap.put("--sampling-method", R.id.sampler_spinner);
        optionsUIIdMap.put("--scheduler", R.id.scheduler_spinner);
        optionsUIIdMap.put("--t5xxl", R.id.stringt5xxl);
        optionsUIIdMap.put("--vae", R.id.stringvae);
        optionsUIIdMap.put("--llm", R.id.stringllm);
        optionsUIIdMap.put("--clip_l", R.id.stringclip_l);
        optionsUIIdMap.put("--type", R.id.quant_spinner);
        //-- pseudo options for setting UI elements --
        optionsUIIdMap.put("--use-taesd", R.id.taesdchecker);
        optionsUIIdMap.put("--no-taesd", R.id.taesdchecker); // "--no-" == inversed
        optionsUIIdMap.put("--use-taesdXL", R.id.taesdXLchecker);
        optionsUIIdMap.put("--no-taesdXL", R.id.taesdXLchecker);
        optionsUIIdMap.put("--vae-tiling", R.id.vaetiling);
        optionsUIIdMap.put("--no-vae-tiling", R.id.vaetiling);
        optionsUIIdMap.put("--diffusion-conv-direct", R.id.convdirect);
        optionsUIIdMap.put("--no-diffusion-conv-direct", R.id.convdirect);
        optionsUIIdMap.put("--use-embeddings", R.id.embeddchecker);
        optionsUIIdMap.put("--no-embeddings", R.id.embeddchecker);
        optionsUIIdMap.put("--extra-options", R.id.stringopt);
        optionsUIIdMap.put("--ext", R.id.ext_spinner);
        optionsUIIdMap.put("LD_LIBRARY_PATH=/vendor/lib64", R.id.usegpu);
        // different option but selection is made via the same spinner:
        optionsUIIdMap.put("--diffusion-model", R.id.model_spinner);
        //-- usual options for compatibilty with "foreign" scripts --
        optionsUIIdMap.put("--prompt", R.id.stringprompt);
        optionsUIIdMap.put("--negative-prompt", R.id.stringnegprompt);
        optionsUIIdMap.put("-W", R.id.stringwidth);
        optionsUIIdMap.put("-H", R.id.stringheight);
    }

    @Override
    public void onClick(@NonNull View view) {
        FileSelector.actionForFileSelector actionToBeExecuted = new action();
        sda = (SDActivity) view.getContext();
        final String[] extensionsArr = sda.getResources().getStringArray(R.array.image_extension_entries);
        usedfileextensions = String.join("|", extensionsArr);
        FileSelector fsel = new FileSelector(sda, MAXSCRIPTFILESIZE, usedfileextensions, logFileExt);
        fsel.recursiveFolderBrowser(new File(sda.sdWorkPath), actionToBeExecuted);
    }

    @NonNull
    private List<String> tokenize(String input) {
        List<String> tokens = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]*)\"|([^\\s\\\\]+)").matcher(input);
        while (m.find()) {
            tokens.add(m.group(1) != null ? m.group(1) : m.group(2));
            // group 1: "words inside quotation marks"  group 2: all_others
        }
        return tokens;
    }

    private void parseShellScript(String input) {
        View v;
        EditText t5xxlEditor = sda.findViewById(R.id.stringt5xxl);
        EditText llmEditor = sda.findViewById(R.id.stringllm);
        EditText vaeEditor = sda.findViewById(R.id.stringvae);
        EditText clip_lEditor = sda.findViewById(R.id.stringclip_l);
        CheckBox usegpu = sda.findViewById(R.id.usegpu);
        usegpu.setChecked(false);
        sda.updEditAndPref(t5xxlEditor, "");
        sda.updEditAndPref(llmEditor, "");
        sda.updEditAndPref(vaeEditor, "");
        sda.updEditAndPref(clip_lEditor, "");
        String workPathPattern = Pattern.quote(sda.sdWorkPath + File.separator);  // used for some entries that are shortened
        List<String> tokens = tokenize(input);
        for (int i = 0; i < tokens.size(); i++) {
            String option = tokens.get(i);
            if (optionsUIIdMap.containsKey(option)) {
                v = sda.findViewById(optionsUIIdMap.get(option));
                String optionValue;
                if (v instanceof EditText) {
                    if (++i < tokens.size()) {
                        optionValue = tokens.get(i);
                        if (v.equals(t5xxlEditor) || v.equals(llmEditor) || v.equals(vaeEditor) || v.equals(clip_lEditor)) {
                            optionValue = optionValue.replaceFirst(workPathPattern, "");
                        }
                        sda.updEditAndPref((EditText) v, optionValue);
                    }
                } else {
                    if (v instanceof Spinner) {
                        if (++i < tokens.size()) {
                            optionValue = tokens.get(i);
                            if (v.equals(sda.findViewById(R.id.model_spinner))) {
                                optionValue = optionValue.replaceFirst(workPathPattern, "");
                            }
                            sda.updSpinnerCheckBoxAndPref((Spinner) v, optionValue);
                        }
                    } else {
                        if (v instanceof CheckBox) {
                            if (v.isEnabled()) {
                                sda.updCheckBoxAndPref((CheckBox) v, !option.contains("--no-"));
                            }
                        }
                    }
                }
            }
        }
    }

    public class action implements FileSelector.actionForFileSelector {
        public void actOn(File selectedItem) {
            try (BufferedReader reader = new BufferedReader(new FileReader(selectedItem))) {
                String cmdline;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    cmdline = reader.lines().collect(Collectors.joining());
                } else { // API 23 (Android 6)
                    StringBuilder result = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        result.append(line);
                    }
                    cmdline = result.toString();
                }
                parseShellScript(cmdline);
            } catch (IOException ignored) {
            }
        }
    }
}
