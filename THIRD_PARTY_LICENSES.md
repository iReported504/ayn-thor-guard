# Third-party licences

Thor Guard contains one file adapted from another project's code. The rest of the code and the scripts are its own.

## ClusterTune

- **Which file:** `src/java/com/thorguard/app/PServer.java`, the call to AYN's PServer service.
- **Where it comes from:** `app/src/main/java/com/aure/clustertune/root/PServerHostLauncher.kt` in ClusterTune 1.5.0. The command checks, the message layout and its comment come from there, ported from Kotlin to Java.
- **Project:** https://github.com/AurelioB/ClusterTune
- **Licence:** MIT. The same notice is inside the APK, in `assets/licenses.txt`.

The licence text, as its author publishes it:

```
MIT License

Copyright (c) 2026 Aurelio Bernal

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
