# 墨棋 InkGo

為電子紙閱讀器設計的原生 Android 圍棋 App。黑白棋盤搭配高對比文字，不用動畫。對弈、算地和覆盤都在裝置上完成，無須登入，也不要求網路權限。

## momoBOOK 實機截圖

| 九路對弈 · GNU Go | 算地 · 黑白領地 | 覆盤 · 回看第 38 手 |
| :---: | :---: | :---: |
| [![九路對弈，白棋剛下在 E3](screenshots/middle.png)](screenshots/middle.png) | [![實心方塊標黑地，空心方塊標白地](screenshots/territory.png)](screenshots/territory.png) | [![覆盤第 38 手，可逐手回看與匯出棋譜](screenshots/review.png)](screenshots/review.png) |

## 安裝

1. 開啟 [GitHub Releases 最新版本](https://github.com/q0821/inkgo/releases/latest)。
2. 在 **Assets** 下載 `.apk`，不要選 `Source code`。目前提供 Android 8.0 以上的 ARM64（`arm64-v8a`）版本，已在彩色 momoBOOK 實機測試。
3. 在閱讀器開啟 APK。若系統提示，允許該檔案管理器安裝未知應用程式，安裝後可關閉這項權限。

**從 v1.1.0 更新：** v1.1.1 起使用正式簽章，無法直接覆蓋舊的 Debug 版。若要保留可繼續下的舊棋局，請先留在舊版。若決定換版，先逐局匯出重要 SGF，確認檔案已存到 App 以外的位置，再移除舊版、安裝新版。移除 App 會刪除本機棋局，墨棋目前不能匯入 SGF 還原進度。後續使用相同正式簽章的新版可以直接更新。

## 開始對弈

新玩家預設 **13 路**。點上方路數可切換 **9、13、19 路**，再點對手名稱選擇玩法。和電腦對弈時你執黑，直接點交叉點落子。

| 對手 | 適合的玩法 |
| --- | --- |
| 落子練習 | 練習連接和吃子。你虛手後，白棋也會虛手。 |
| 吃子練習 | 練習辨認吃子和救子的機會。 |
| 攻防練習 | 針對吃子和救子預讀三手：電腦落子、你回應、電腦再落子。 |
| 攻防進階 | 針對局部吃子和救子，黑白輪流預讀合計六手。 |
| 實戰練習 | 用本機 GNU Go 3.8（level 4）練習全盤攻防。 |
| 熟手對弈 | 使用本機 GNU Go 3.8（level 10），較大棋盤可能需要較長思考時間。 |
| 雙人對弈 | 兩人共用一台裝置，輪流執黑、白落子。 |

難度是練習選項，不代表正式段級位。

點「新局」可選不讓子或讓 **2–9 子**。棋力差距小可先試 2–3 子，差距較大可試 4–6 子；棋盤越小，相同子數的優勢越大。讓子時黑棋先擺好，第一手由白棋下。若原局已落子，開新局會保存原局。

### 本機玩家與每日死活

從棋盤上方的玩家選單切換、新增或改名，不用註冊。初始只有「玩家 1」，舊版棋局與棋譜會保留在這個玩家名下。

點「每日死活」做當天的題目。棋盤只放大顯示解題所需的區域。題目會寫明誰先、要做活或吃掉哪串，並在棋盤上標記目標。每位玩家各自保留首次作答、提示、完成與待複習狀態；重練不會覆蓋首次結果。30 道直三、曲三變化依日期循環，漏一天不用補進度。

### 收官與算地

雙方連續**虛手**會自動結算。也可以點「算地」先看估計結果，再選「續弈」或「判勝負」。採數子法，計入活子與圍住的空點；墨棋不讓子時白貼 7.5 目，讓子時白貼 0.5 目。

叉號是自動估計的死子，複雜死活可能判錯。點棋串可以整串切換死活；已結算的棋局可點「重新算地」修正。

### 保存與覆盤

目前棋局會自動保存。開新局後，上一局可在右上角「棋譜」找到。進入覆盤後，使用「上一手／下一手」或機身翻頁鍵逐手查看；點「匯出」另存 SGF 棋譜。翻頁鍵須由裝置送出翻頁或音量按鍵事件。

結算後若有白棋吃黑棋的片段，可用「看一手」找出最後一口氣，或從被吃前試下另一手。試下不會改動原棋譜。

## 從原始碼建置

使用 macOS 或 Linux，準備 JDK 17、Android SDK Platform 34、Build Tools 34.0.0、NDK 27.1.12297006，以及 `bash`、C 編譯器、`make`、`curl`、`tar` 和 `shasum`。將 `ANDROID_HOME` 指向 Android SDK；若 NDK 不在預設目錄，另設 `ANDROID_NDK_HOME`。

在專案根目錄執行：

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

APK 位於 `app/build/outputs/apk/debug/app-debug.apk`。首次建置需要連網下載 Gradle、相依套件和 GNU Go 原始碼；安裝後對弈不需要網路。

### 建置正式版

執行 `./gradlew :app:assembleRelease :app:testReleaseUnitTest`，再用 Android SDK 的 `apksigner` 和自己的金鑰簽署 `app/build/outputs/apk/release/app-release-unsigned.apk`。自行簽署的 APK 不能覆蓋官方版。

驗證下載的 APK 時，可執行 `apksigner verify --print-certs 檔名.apk`。自 v1.1.1 起，官方**簽署憑證**的 SHA-256 指紋為：

```text
a06f200d76955d71f081505c3d4fc0ca8a217896a1c79907e452d79ac58f232d
```

這是簽署者憑證的指紋，不是每版不同的 APK 檔案雜湊。

## 授權

墨棋 © 2026 q0821，採用 [GNU General Public License 第 3 版](LICENSE)（`GPL-3.0-only`），不附任何擔保。各正式版的對應原始碼可在同版號的 [GitHub Releases](https://github.com/q0821/inkgo/releases) 下載。

### GNU Go

[GNU Go](https://www.gnu.org/software/gnugo/) 是獨立執行的 GPL 圍棋引擎，墨棋透過 GTP 與它溝通。[建置腳本](engine/build.sh) 會驗證原始碼的 SHA-256，再交叉編譯為 ARM64。APK 的 `assets/` 內附引擎原始碼、建置腳本與授權條款 `GNU-Go-COPYING.txt`。
