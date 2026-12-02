## _Before you read on, please note:_

_Starting January 2027, a silent update, nonconsensually pushed by Google, will block every Android app whose developer hasn't registered with Google, signed their contract, paid up, and handed over government ID. More details here:  [**KEEP ANDROID OPEN**](https://keepandroidopen.org/en/)_
***

# This is the sdcpp-on-android project

## Purpose:
An interface for Stable Diffusion, with focus on image generation by entering text prompts. This project depends entirely on the excellent work of leejet and his contributors writing the **stable-diffusion.cpp** project ( https://github.com/leejet/stable-diffusion.cpp ). Many thanks for their efforts! Note that this implementation only uses a small subset (T2I) of sd.cpp's full feature set.

## Installation Instructions: 
See Build Instructions below. You may need to allow 'Install from unknown sources' when prompted.

## Usage Guide: 
### Download at least one valid stable diffusion model file on your device.
Use your favourite browser and store the model files below 'Download', but you may want to create a dedicated folder (e.g., 'Download/Models') to stay organized. Some suggestions for suitable models are:
* https://huggingface.co/akleine/sdxs-512
* https://huggingface.co/second-state/stable-diffusion-v1-5-GGUF
* https://huggingface.co/akleine/tiny-sd-turbo_q8_0
* https://huggingface.co/mrfatso/NitroFusion-GGUF
* https://huggingface.co/akleine/sdxs-09
* https://huggingface.co/sd-community/sdxl-flash-mini
* https://huggingface.co/segmind/SSD-1B
* https://huggingface.co/segmind/Segmind-Vega
* https://huggingface.co/leejet/Z-Image-Turbo-GGUF
* https://huggingface.co/leejet/FLUX.1-schnell-gguf

For some of these you should load helper files. **Tiny AutoEncoder** models are the most highly recommended, look here:
* https://huggingface.co/madebyollin/taesd
* https://huggingface.co/madebyollin/taesdxl
* https://huggingface.co/madebyollin/taef1

Keep in mind: some models require more additional files and a very powerful device.

### Grant permissions
Confirm the required storage permissions (see Security & Privacy Note below).

### Generate an image in three steps
The generated image files (ext is one of JPG, PNG or WEBP) are saved in 'Download' folder, called outputXXXXXXXXXX.ext , where XXXXXXXXXX is the Unix timestamp of when the generation started, but you can change the filename by using the ```--output``` option inside the ```additional options:``` field.
If desired also a log file is written, called outputXXXXXXXXXX.ext.log.txt. Similar a script file (outputXXXXXXXXXX.ext.sh) is written. This is useful for subsequent repetitions of the process either in Termux or here inside the app, after loading it via the ```LOAD PARAMS FROM SCRIPT``` button.
    
#### Example: Generate an SDXS image (within seconds)

| Step 1: first enter some input:|
| :----- |
| ![](assets/step41.jpg) |


| Step 2: wait some seconds (in fact, the screen is dimmed):|
| :----- |
| ![](assets/step22.jpg) |


| Step 3: view your result:|
| :----- |
| ![](assets/step23.jpg) |
 

#### Example: an SDXL style image (via SSD1B, needs much more time)

| Step 1: first enter some input:|
| :----- |
| ![](assets/step51.jpg) |


| Step 2: wait some time (in fact, the screen is dimmed):|
| :----- |
| ![](assets/step32.jpg) |


| Step 3: view your result:|
| :----- |
| ![](assets/step53.jpg) |
 
        
## Build Instructions: 
Import the project to Android Studio and build it, then execute the built APK on your device by sideloading it via ADB. You also are free to build the native library part by yourself, see below.

## License:
MIT, the same license as sd.cpp.

## Security & Privacy Note: 
This app requires extensive storage permissions to function. It needs to read access to load the model files you provide and write access to save the generated images. We value your privacy and no data is collected or transmitted by this app. You can verify this by reviewing the source code.

## Native code:
**IMPORTANT**: this project contains some compiled code. You are encouraged to build the sd executables yourself using Android NDK, see the sd.cpp build documentation:  https://github.com/leejet/stable-diffusion.cpp/blob/master/docs/build.md .

### 1. libsd.so (for CPU)

libsd.so is small and quick sd.cpp executable library for CPU. It is *forked* from sd.cpp (```stable-diffusion.cpp-JetsonNano```), see here: https://github.com/akleine/stable-diffusion.cpp-JetsonNano/commit/979d9b7 .
The binaries (for 32 bit and for 64 bit) were built in Termux using the following commands:

```sh
cmake .. -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=/data/data/com.termux/files/home/android-ndk-r27b/build/cmake/android.toolchain.cmake \
  -DANDROID_PLATFORM=android-28 \
  -DANDROID_ABI=arm64-v8a  # for 32 bit use: armeabi-v7a \
  -DGGML_OPENMP=OFF \
  -DSD_OPENCL=OFF

ninja
cd bin
strip sd
```
After compiling rename the executables from 'sd' or 'sd-cli' to 'libsd.so' and place it in ```app/src/main/jniLibs/arm64-v8a```  respectively  ```app/src/main/jniLibs/armeabi-v7a```  folder. (This renaming is needed due android restrictions.)

### 2. libsdopenCL.so (for Adreno GPU)

libsdopenCL.so is built from from sd.cpp, see here: https://github.com/leejet/stable-diffusion.cpp/commit/a0c8508 .
As mentioned you are encouraged to build the sd-cli (64 bit) executable yourself.  At first get a current commit from https://github.com/leejet/stable-diffusion.cpp and read more about using openCL (for Adreno GPU) here: https://github.com/leejet/stable-diffusion.cpp/blob/master/docs/build.md . Then change the above script to:

```sh
cmake .. -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=/data/data/com.termux/files/home/android-ndk-r27b/build/cmake/android.toolchain.cmake \
  -DANDROID_PLATFORM=android-28 \
  -DANDROID_ABI=arm64-v8a \
  -DGGML_OPENMP=OFF \
  -DSD_OPENCL=ON

ninja
cd bin
strip sd-cli
# patchelf --replace-needed libOpenCL.so.1 libOpenCL.so sd-cli
mv sd-cli libsdopenCL.so
```
After compiling rename the executable from 'sd-cli' to 'libsdopenCL.so' and place it near to 'libsd.so' . During execution, this app searches for a file named 'libsdopenCL.so' and suggest using it.

### 3. libchkopenCL.so

libchkopenCL.so is a tiny lib for detecting an openCL driver, see ```native/opencltest.c``` .