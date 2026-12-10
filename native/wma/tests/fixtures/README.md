# WMA 合成回归样本

- `standard-v1.wma` / `standard-v2.wma`：约 1.6 秒的 523.25 Hz 合成音，分别用 FFmpeg `wmav1` / `wmav2` 编码，包含中文标题、歌手和专辑标签。
- `pro-5.1.wma` / `lossless-24.wma`：0.75 秒自行合成的 24 位 PCM 正弦音（每声道频率为 `440 + 71 * 声道序号` Hz），由 Windows Media Format SDK 写成 48 kHz 5.1 WMA Pro / 96 kHz 双声道 WMA Lossless。分别用于检查下混和无损样本精度。

全部样本均不含第三方录音。`smoke --file` 也可以对自有 WMA 样本运行格式校验。
