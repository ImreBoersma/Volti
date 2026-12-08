# OCR models

The OCR of scans (`render/Ocr.kt`, #105) uses two PaddleOCR PP-OCRv5 models in `app/src/main/assets/ocr/`. They are Apache-2.0. ONNX Runtime (MIT) runs them.

| File | Source | SHA-256 |
|---|---|---|
| `det.onnx` | Hugging Face `PaddlePaddle/PP-OCRv5_mobile_det` | `d5de5df358366210d16419b9636a2fc1efa5d7a20688f38a7869ec7b1a4f4f7d` |
| `rec.onnx` | Hugging Face `PaddlePaddle/latin_PP-OCRv5_mobile_rec` | `995b0f5f28d2073896a78c03b5b863eae6af3744bafa0245b8522beea6994927` |
| `latin_dict.txt` | `PostProcess.character_dict` in the `inference.yml` of `latin_PP-OCRv5_mobile_rec`, one character on each line | `ccbcc45730b3fbbd9050c5bc74db6a99067141ef1035e3d14889a84a6b9b1aff` |

## Make them again

From each Hugging Face repository, download `inference.json`, `inference.pdiparams` and `inference.yml`. Then convert each model with paddle2onnx:

```sh
paddle2onnx --model_dir <folder> --model_filename inference.json --params_filename inference.pdiparams \
    --save_file <det or rec>.onnx --opset_version 14
```

When you replace a model, update the checksum here. Then run `PageTextTest.readsTheCreditsOfAScan` and `SuggestedNameTest` on an emulator.

## What the code expects

- Detection: BGR input, the longest side 960, each side a multiple of 32, normalised with mean `[0.485, 0.456, 0.406]` and spread `[0.229, 0.224, 0.225]`. The output is one probability of text for each pixel.
- Recognition: BGR input of height 48, normalised as `(x / 255 - 0.5) / 0.5`. The output is CTC: class 0 is blank, class i is line i of `latin_dict.txt`, and the last class is a space.
