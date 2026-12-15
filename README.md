# MoeMoeSecretary — bản Android (`:core` + `:data`)

Trạng thái: `:core` và `:data` xanh hết. `:overlay` (cửa sổ nổi) và `:app` (giao diện Compose) **mới viết, chưa biên dịch / chạy thử**
(phần Android không chạy được trong môi trường soạn thảo). Kotlin 2.1.10 theo yêu cầu của IDE.

Nếu test đỏ hoặc build lỗi: các module in lỗi ngay trong tab Build (tên test + thông báo + stack trace). Chép phần đó gửi lại.

## Đợt sửa 1 (nhóm 1–3) — CHƯA biên dịch / chạy thử, cần bạn chạy test (đã đối chiếu tĩnh, mô phỏng tay)

**1. Bấm "Tắt nhân vật" thì app đơ — đã tìm ra nguyên nhân (tĩnh, chưa chạy thật).** Chuỗi gây deadlock xác định (không phải may rủi):
`destroy()` gọi `engine.shutdown()` → engine phát `Save(immediate = true)` → `host.save` chạy `scope.launch { saveNow }` trên
`Dispatchers.Main.immediate` nên chạy NGAY tại chỗ: nó giữ mutex của `DebouncedSaver` rồi treo chờ DataStore. DataStore chạy khối `edit { }`
trong ngữ cảnh của người gọi (= luồng chính), nên cần luồng chính để xong. Ngay sau đó `destroy()` gọi tiếp `runBlocking { saveNow }`
trên luồng chính: chờ mutex đang bị giữ → luồng chính kẹt vĩnh viễn → cả app đơ (dịch vụ chạy cùng tiến trình với giao diện).
Đã sửa:
- `SettingsStore` luôn ghi trong `withContext(Dispatchers.IO)` (không còn phụ thuộc luồng của người gọi); thêm `saveNowAsync` (không chặn,
  giữ thứ tự, không ghi lùi); thêm `SettingsStore.shared(context)` và `ProcessScopes.io` (phạm vi toàn tiến trình: lần ghi cuối không bị huỷ theo service).
  `:app` và dịch vụ nổi nay dùng CHUNG một `SettingsStore` (trước đây hai bản, hai mutex).
- `OverlayController.destroy()` bỏ `runBlocking`; việc ghi cuối đi qua `Effect.Save(immediate)` → `saveNowAsync`.
- Controller có `Job` riêng, `destroy()` huỷ hết việc còn dở (nạp tàu, đổi trang phục, chat, giọng, bộ lắng nghe cài đặt) và đặt cờ `destroyed`
  (`run()` / `showNotice()` thành no-op) → không còn việc nào tự thêm bong bóng / cửa sổ hiệu ứng sau khi tắt; gỡ từng cửa sổ trong `runCatching`.
Test JVM mới: `SettingsStoreTest` (phép thử "treo": DataStore thật, một lần ghi, luồng "chính" bị chặn — bản cũ treo, bản mới xong; phép thử thứ tự nhiều lần ghi: DataStore giả trong bộ nhớ, vì ghi thật nhiều lần liên tiếp đã thất bại âm thầm trên máy Windows — nghi do `File.renameTo` không ghi đè được tệp có sẵn trên JVM Windows, chưa xác nhận; `SettingsStore` nay có tham số `onError` để test thấy lỗi ghi), `DebouncedSaverTest.saveNowAsync…`.

**3. Voice Login khi khởi động — đã port.** `InteractionEngine.greet(now)` (như `_on_ship_loaded` trong controller.py): phát Login > Self Introduction >
Acquisition của trang phục đang mặc (thiếu thì lấy bản mặc định), có giọng thì phát giọng; không có câu nào thì hiện "đã sẵn sàng". Không tính điểm.
`OverlayController.loadCharacter` gọi nó sau khi ảnh đã hiện. Test: `InteractionEngineTest` (6 test `greeting…`).

**2. Lỗi voice của Nagato — đã tìm ra nguyên nhân từ ship.json thật, đã sửa.** `diagnose_ship_json.py` trên file bạn gửi cho thấy cả 7 tên nhóm thoại bị
**lặp đôi**: `'Default Skin Default Skin'`, `"Great Fox's Respite Great Fox's Respite"`... (tên trang phục thì bình thường: `Default`, `Wedding`...). `SkinMatch` chỉ ghép trang phục `Default`
với nhóm tên `Default` / `Default Skin`, nên nhóm mặc định mồ côi → `defaultQuotes()` rỗng → Pledge (nhấn giữ, trao nhẫn), thoại dự phòng, chào đều hỏng cùng lúc;
trang phục `Default` không có thoại riêng, còn `Original` bị ghép nhầm sang nhóm Default theo thứ tự. Chưa biết MÃ HTML thật nào của Wiki sinh ra chữ lặp
(mình không vào được Wiki từ sandbox; bản Python dùng cùng cách lấy tiêu đề nên rất có thể cũng bị), vì vậy sửa ở mức dữ liệu, chịu được mọi nguồn gây lặp:
- `SkinMatch.collapseRepeated` (chỉ gom khi nửa đầu == nửa sau theo từng từ; tên không lặp giữ nguyên từng ký tự) và `SkinMatch.canonicalGroupName` (thêm "Default Skin" → "Default").
- `WikiParsers.skinDisplayName` gom tiêu đề lặp ngay lúc phân tích (tải tàu mới).
- `ShipCache.readShip` chuẩn hoá lại tên nhóm của cache CŨ khi đọc → ship.json hiện có trên máy bạn tự đúng, KHÔNG cần xoá cache hay tải lại.
Kết quả ghép sau sửa (khớp `skinmatch.py` chạy trên cùng dữ liệu): Default→`Default`; Original→(không có); Wedding→`Great Fox's White Gown (Oath Skin)`; Sleepy / New Year / Casual / Party / Spring →
các nhóm Respite / Shining Furisode / Vacation / Procession / Blessed Bonds. Nhóm `Default` có 35 câu có giọng, gồm Login và Pledge.
Test mới: `NagatoCachedDataTest` (dùng chính ship.json thật làm resource `nagato_ship_cached_doubled.json`: bản lỗi không ghép được, bản sửa ghép đúng, nhấn giữ phát Pledge, chào phát Login),
`WikiParsersTest.repeatedHeadingTextIsCollapsed`, `ShipCacheTest.oldCacheWithRepeatedGroupNamesIsReadInCanonicalForm`.
Lệch so với Python: bản Python chưa có phép gom này (golden vector không đổi). Nếu bạn xác nhận Python cũng bị, nên vá tương tự `_skin_display_name` trong scraper.py (3 dòng) rồi chạy lại exporter.

### Bạn kiểm tra tay (phần Android không test JVM được)
1. `./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest` — gửi lại log nếu đỏ (đặc biệt `SettingsStoreTest`: nếu `PreferenceDataStoreFactory` không tìm thấy, thêm vào `data/build.gradle.kts`: `testImplementation("androidx.datastore:datastore-preferences-core:1.1.1")`).
2. Bật nhân vật → chạm vài lần → đợi 1 giây → **Tắt nhân vật**: giao diện app phải còn mượt (cuộn tab, bấm nút), nhân vật + bong bóng biến mất hẳn. Lặp 5 lần, thử cả khi bong bóng đang hiện và khi vừa đổi trang phục.
3. Sau khi tắt rồi mở lại app: điểm tương tác vừa chạm phải còn nguyên (lần ghi cuối đã chạy).
4. Bật Nagato (KHÔNG xoá cache): bong bóng đọc câu Login kèm giọng; nhấn giữ phát Pledge; trao nhẫn phát Pledge; chạm thường phát thoại bình thường.
5. Logcat thẻ `MoeShip` khi nạp Nagato phải ghi `nhóm thoại=[Default, Great Fox's White Gown (Oath Skin), ...]` (không còn lặp đôi) và `ghép=[Default, null, Great Fox's White Gown ...]`.
6. Thử một tàu khác chưa có trong cache (tải mới từ Wiki) để chắc phần gom ở `parseQuotes` không làm hỏng tàu bình thường.

## Đợt sửa 2 (nhóm 4–5: nhập JSON + khung chỉnh điểm) — CHƯA biên dịch / chạy thử

**4. Nhập JSON không áp dụng — nguyên nhân (đọc mã, chưa chạy):** nhập chỉ `store.saveNow(...)`. Khi dịch vụ chạy, `onExternalSettings` cố ý giữ điểm / quà / nhẫn / vị trí của engine nên bỏ qua
giá trị nhập; rồi lần ghi kế tiếp của engine (kể cả `shutdown()` khi tắt) lại ghi bản cũ đè lên DataStore → điểm nhập mất. Khi dịch vụ tắt thì ghi thẳng là đủ (lần bật sau đọc đúng).
Đã sửa — một đường nhập tường minh, các thao tác thường vẫn KHÔNG ghi đè tiến trình:
- `:app` đọc file → `ProgressEditor.reconcileImport(hiện tại, file)` → `store.saveNow(bản nhập)`; nếu dịch vụ chạy thì gửi thêm lệnh `OverlayIntents.sendImport` (`ACTION_IMPORT_SETTINGS`, JSON trong extra).
- Controller → `engine.importSettings`: thay TOÀN BỘ (kể cả điểm, quà, tuyên thệ, vị trí) và phát `Save(immediate)`; rồi áp dụng giao diện (đổi tàu / kích thước / vị trí).
- Ghi DataStore trước rồi mới gửi lệnh để không mất nếu lệnh đến lúc dịch vụ chưa kịp sẵn sàng; hai bên cùng ra một bản nên không xung đột.
- Chỉ sửa điểm trong file xuất thì quà tự đối soát theo điểm mới (quy tắc dưới); file sửa cả `pending_gifts` / `claimed_gifts` thì giữ nguyên văn file. Tuyên thệ lấy từ file.

**5. Khung chỉnh điểm (tab Nhân vật).** Ô nhập 0–999999 → xác nhận → áp dụng cho nhân vật hiện tại. Dịch vụ chạy: lệnh `ACTION_SET_POINTS` → `engine.setPoints` (đổi ngay, ghi ngay,
cập nhật biểu tượng quà / nhẫn, báo "có quà" / "nhẫn" nếu mới xuất hiện). Dịch vụ tắt: `ProgressEditor.withPoints` trên bản mới nhất rồi ghi thẳng DataStore. Cả hai dùng CÙNG hàm thuần `ProgressEditor.withPoints`.
Khoá điểm là tên tàu trên Wiki (đúng khoá engine dùng): khi tắt lấy từ cache theo ô "tên nhân vật" (chưa tải lần nào thì khung báo cần tải trước).
Quy tắc khi điểm đổi (thống nhất, nằm ở `ProgressEditor`):
- Bậc 50 / 100 / 150 và nhẫn (≥150, chưa kết hôn, không mặc Oath Skin) được SUY RA từ điểm, không có trạng thái riêng.
- Hộp quà mỗi 1000 điểm: mốc đã đạt mà chưa nhận → thành quà chờ (kể cả tăng vượt nhiều mốc); mốc đã nhận mà vượt điểm mới → bỏ dấu "đã nhận" (qua lại sẽ được quà lại); quà chờ vượt điểm mới → xoá.
- Tuyên thệ KHÔNG đổi theo điểm (muốn xoá dùng "Đặt lại điểm & quà").
Test JVM mới: `ProgressEditorTest` (quy tắc, nhập file, engine `setPoints` / `importSettings`), `UiLogicTest` (ô điểm, khoá nhân vật), `SettingsBackupTest.affinityEditedInAnExportedFileIsAppliedByTheImportPath`.

### Bạn kiểm tra tay (đợt 2)
1. Chạy bộ test như cũ.
2. **Dịch vụ chạy:** Tab Nhân vật → nhập điểm 1100 → Áp dụng: số điểm đổi, hiện biểu tượng quà; mở quà được quà 1000; nhập 160 → hiện nhẫn (nếu chưa kết hôn). Nhập 20 → nhẫn biến mất.
3. **Dịch vụ tắt:** tắt nhân vật, đổi điểm ở tab Nhân vật, bật lại: điểm / quà đúng như đã đặt.
4. **Nhập JSON:** Công cụ → Xuất → sửa `interaction_counts` của nhân vật hiện tại (và để nguyên quà) → Nhập, làm 2 lần: (a) khi nhân vật đang chạy, (b) khi đã tắt rồi bật lại. Cả hai phải thấy điểm mới, quà theo quy tắc, và KHÔNG bị ghi đè lại sau vài giây / sau khi tắt.
5. Nhập file có đổi tàu / kích thước: nhân vật phải tải tàu mới / đổi cỡ ngay.
Chưa làm: xuất ngay trước khi tương tác có thể chậm tới ~1,5 giây so với điểm trong engine (DataStore ghi gộp).

## Đợt sửa 3 (bong bóng thoại + nhóm 6 chatbot + nhóm 7 giao diện) — CHƯA biên dịch / chạy thử

**Bong bóng thoại bị khuất khi chữ dài.** Nguyên nhân (đọc mã): bề rộng chữ cố định 300 / 360dp + lề trong 24dp = 324 / 384dp, lớn hơn bề ngang nhiều điện thoại (360-412dp) nên tràn mép;
và chiều cao không bị giới hạn nên lời trả lời dài của chatbot vượt khỏi màn hình. Đã sửa (`BubbleMath` + `SubtitleBubble`, logic thuần có test):
- Bề rộng chữ = mức ưa thích (như bản Windows) nhưng không vượt màn hình trừ lề (`fitTextWidthPx`).
- Chiều cao tối đa = chỗ trống phía TRÊN nhân vật hiện tại (nhân vật càng to / càng cao thì càng ít chỗ), tối thiểu 35% màn hình, tối đa cả màn hình trừ lề (`maxBubbleHeightPx`).
- Quá cao thì co chữ dần tới 75% (`fitScale`), vẫn quá thì cắt bớt dòng cuối và thêm "…" (`maxLinesFor`).
- Đổi cỡ nhân vật / xoay màn hình / nhân vật lên sát đỉnh: bong bóng dựng lại cho vừa (kéo ngang thì chỉ dời, không dựng lại).

**6. Chatbot.**
- *Nhà cung cấp:* khoá mới dùng lại tên `chat_provider` của Python với ngữ nghĩa Android: `gemini` (mặc định, model `gemini-3.5-flash-lite`, địa chỉ OpenAI-compat của Google), `openai`, `groq`, `openrouter`, `custom`.
  Ô Base URL được thay bằng danh sách chọn; chỉ "Tuỳ chỉnh" mới hiện ô địa chỉ (báo lỗi nếu không phải https thay vì lặng lẽ quay về mặc định). Đổi nhà cung cấp thì địa chỉ + model mặc định của nhà đó đi theo.
  Làm sạch (`ChatProviders.resolve`): nhà có sẵn mà địa chỉ khác -> `custom` (giữ địa chỉ của bạn); thiếu / lạ nhà cung cấp -> đoán theo địa chỉ; file cũ (OpenAI mặc định cũ) tự thành `openai`; `chat_provider: gemini` kiểu Python (không có địa chỉ) thành Gemini OpenAI-compat.
  Model mặc định theo nhà: gemini-3.5-flash-lite / gpt-4o-mini / llama-3.3-70b-versatile / openai/gpt-4o-mini (OpenRouter); các tên này là mặc định có thể đổi, mình chưa kiểm chúng còn tồn tại.
- *Bộ nhớ dài hạn — kết luận: PORT ĐƯỢC, hợp kiến trúc.* Engine vẫn thuần: thêm `Effect.CallSummary` (host chạy nền bằng cùng API), `onSummaryReply` / `onSummaryError`; lưu thêm `long_term_memory` + `summarized_count` trong chat_history.json (khoá thêm, file cũ vẫn đọc được).
  Khác bản Python ở một điểm: Python cắt cửa sổ gửi kèm, Android giữ cửa sổ `chat_history_limit` cố định và dùng con trỏ `summarized_count`: đủ 10 tin CŨ nằm ngoài cửa sổ và chưa tóm tắt thì tóm tắt một lượt (tối đa 1500 token, nhiệt độ 0,3) rồi dịch con trỏ; lịch sử đầy đủ vẫn xem được.
  Mỗi lượt chat gửi persona + ký ức ghim ngay sau (persona luôn gửi lại đầy đủ nên tính cách không trôi). Tóm tắt lỗi: hoãn thử lại sau 6 tin; không có API Key thì không tóm tắt; file cũ chưa có con trỏ: bỏ qua phần lịch sử cũ (không tóm tắt hàng loạt ở lần trả lời đầu).
  Chi phí: thêm khoảng 1 lệnh gọi API cho mỗi 10 tin mới (cùng khoá, cùng nhà cung cấp) — để ý hạn mức miễn phí của Gemini / Groq.
- *Luật persona mới* (luật 4): nói chuyện thân mật, tự nhiên, tránh giọng quá trang nghiêm nhưng vẫn giữ đúng tính cách; luật an toàn khủng hoảng vẫn là luật cuối (6) và vẫn cho phép dừng đùa.
- Exporter đã cập nhật (`spec_persona`, `spec_provider`, `memory_cases`) và `golden_vectors.json` sinh lại (đã kiểm: chạy exporter trên bản gốc cho ra file đồng nhất từng byte trước khi sửa; sau khi sửa chỉ đổi các mục settings / chatbot).
- Tệp lịch sử `chat_history.json` có thêm hai khoá `long_term_memory` và `summarized_count` (bản đọc cũ bỏ qua; tệp cũ thiếu khoá thì coi như chưa có ký ức).
- Test: `ChatMemoryTest` (vector Python + con trỏ + engine; engine cần kho phiên DÙNG CHUNG như host, vì nó so phiên bằng `===`), `SettingsTest.chatProviderRulesAndSwitching`, vector `settings.sanitize` (13 ca nhà cung cấp mới).

**7. Giao diện Sáng / Tối / Theo hệ thống.** Khoá mới `theme_mode` (`system` mặc định | `light` | `dark`; giá trị lạ -> `system`), chọn ở tab Trang chủ > "Giao diện". Bảng màu xanh băng đơn sắc (`Theme.kt`):
gradient #6082B6 -> #A7C7E7 -> #D6E6F2 cho nút chính (`MoeButton`), nút đang chọn và gạch nhấn dưới tiêu đề mỗi thẻ; Sáng: nền #F8FAFC, thẻ = màu chính phủ 12%, chữ #1E293B;
Tối: nền #0F172A, thẻ #1E293B, chữ #F1F5F9, gradient trầm hơn (#2F4A73 -> #46648F -> #5F7FAA). Công tắc / thanh trượt / tab dùng màu chính phẳng của bảng màu (Material không vẽ gradient cho chúng).
Máy đang ở chế độ tối thì nền cửa sổ lúc khởi động cũng tối (`values-night`). Bong bóng thoại và ô chat trên màn hình giữ nguyên màu cũ (chưa theo giao diện).

### Bạn kiểm tra tay (đợt 3)
1. Chạy bộ test như cũ; gửi log nếu đỏ.
2. **Bong bóng:** nhân vật bình thường / cỡ lớn (1,5-2,0) / ở sát đỉnh màn hình; trả lời chatbot dài (hỏi "kể chuyện dài đi"): bong bóng phải nằm gọn trong màn hình, chữ co dần, quá dài thì kết thúc bằng "…". Thử xoay ngang.
3. **Chatbot:** mở tab Chatbot, đổi nhà cung cấp (model + địa chỉ đổi theo; "Tuỳ chỉnh" mới hiện ô địa chỉ), dán API Key Gemini, "Kiểm tra kết nối". Thử nhập `http://...` ở "Tuỳ chỉnh": phải báo lỗi và không lưu.
4. **Bộ nhớ:** đặt "Số tin nhắn ngữ cảnh" = 2 (nhỏ nhất) để thấy nhanh: sau khoảng 6 cặp hỏi - đáp, mở chat_history.json (`adb exec-out run-as com.moemoesecretary.android cat files/ships/<Tàu>/chat_history.json`)
   phải có `long_term_memory` khác rỗng và `summarized_count` = 10; hỏi lại điều đã nói ở đầu cuộc trò chuyện, nhân vật phải nhớ.
5. **Giọng điệu:** hỏi vài câu bình thường, nhân vật nói gần gũi hơn nhưng vẫn đúng chất.
6. **Giao diện:** Trang chủ > Giao diện: Sáng / Tối / Theo hệ thống; đóng mở lại app, lựa chọn phải còn; xuất / nhập JSON có khoá `theme_mode`.

## Đợt sửa 4 (cánh hoa không đi theo nhân vật) — CHƯA biên dịch / chạy thử

Nguyên nhân: bản Windows vẽ cánh hoa / hào quang ngay trong cửa sổ nhân vật nên tự đi theo khi kéo; bản Android vẽ ở cửa sổ hiệu ứng TOÀN MÀN HÌNH với toạ độ tuyệt đối, nên kéo nhân vật giữa nghi thức thì hạt đứng yên.
Sửa: `ParticleSystem.shift(dx, dy)` (thuần, có test: dời giữa chừng cho đúng kết quả như bắt đầu nghi thức ở chỗ mới, kể cả hạt duy trì và hào quang) + `FxView.shiftEffects`;
controller theo dõi điểm chân của nhân vật (`fxFoot`) và dời hiệu ứng đúng độ lệch mỗi khi nhân vật bị kéo hoặc bố cục đổi (`followFx`, gọi trong `dragTo` và `applyLayout`).
Kiểm tay: trao nhẫn, trong lúc cánh hoa đang rơi hãy kéo nhân vật đi nhiều hướng (kể cả sát mép màn hình): hào quang, cánh hoa, tim, tia sáng phải đi theo; hạt đã rơi thấp cũng dời cùng.
Chưa xử lý: nhẫn đang bay về ô neo (0,28 giây) không được dời nếu bạn kéo nhân vật đúng lúc đó.

## Đợt sửa 5 (ứng dụng sập khi chat) — CHƯA tìm ra dòng gây sập, đã bịt các chỗ có thể sập và thêm Nhật ký lỗi

Chưa có stack trace nên CHƯA khẳng định nguyên nhân. Đã đọc toàn bộ đường chat (ô nhập → engine → API → bong bóng → lưu lịch sử) và bịt các chỗ có thể sập vì ngoại lệ không được bắt:
- `OverlayController`: coroutine có `CoroutineExceptionHandler` (trước đây `saveChat` chạy `scope.launch(Dispatchers.IO) { historyStore.save(...) }` không bắt lỗi: ghi tệp lỗi là sập cả ứng dụng); `run()` bắt lỗi khi thực thi hiệu ứng;
  `onSend` / `handleAction` bắt lỗi (gửi tin lỗi thì báo "lỗi chat" thay vì sập); mọi lỗi bắt được đều vào Logcat (thẻ `MoeOverlay`) và Nhật ký lỗi.
- `OkHttpChatTransport`: API Key dán thừa xuống dòng / chữ có dấu làm OkHttp ném `IllegalArgumentException` → nay thành lỗi `bad_key` có thông điệp rõ.
- Nút "Kiểm tra kết nối" chỉ bắt `ChatApiError`, mọi lỗi khác làm sập ứng dụng → nay bắt hết và hiện ra.
- MỚI: **Nhật ký lỗi** (`CrashLog`, `MoeApp`): ứng dụng tự ghi stack trace của lần sập vào `filesDir/last_crash.txt`; mở lại ứng dụng → tab Công cụ có mục "Nhật ký lỗi" (Sao chép / Xoá). Không cần adb.
Test: `CrashLogTest` (ghi / đọc / cắt / không ném lỗi; Key sai ký tự → `bad_key`).

Bạn làm giúp: nếu vẫn sập, mở lại ứng dụng → tab Công cụ → "Nhật ký lỗi" → Sao chép và gửi lại. Hoặc Logcat: `adb logcat -d -b crash` (hoặc lọc `FATAL EXCEPTION`).

## Đợt sửa 6 (:app không biên dịch) — CHƯA biên dịch lại

- Lỗi thật trong mã (từ đợt 5): `ChatbotTab` dùng `context` để ghi Nhật ký lỗi mà không khai báo. Đã thêm `val context = LocalContext.current`.
- `Unresolved reference 'MoeButton' / 'LocalMoeColors'`: cả hai nằm trong `app/src/main/kotlin/com/moemoesecretary/app/Theme.kt` (có trong zip). Gặp lỗi này nghĩa là thư mục đang build thiếu hoặc còn bản cũ của tệp đó: giải nén đè toàn bộ zip.
- Chạy test với `--continue` để một lượt thấy hết lỗi của mọi module.

## Đợt sửa 7 (sập khi gửi chat) — đã tìm ra nguyên nhân, CHƯA chạy lại trên máy

- `MEMORY_BULLET` (`ChatModels.kt`) dùng cờ Unicode nội tuyến mà Android không hỗ trợ: `PatternSyntaxException` khi nạp lớp, bấm Gửi là sập. JVM chấp nhận cờ này nên test không bắt được.
- Đã thay bằng lớp ký tự tường minh. Thêm `AndroidRegexTest` quét mã chính tìm cờ bị cấm (nếu chỉ sửa module khác, chạy `:core:test --rerun` để test này chạy lại).
- Kiểm tay: gửi vài tin; đặt số tin ngữ cảnh = 2, chat khoảng 6 cặp để bản tóm tắt trí nhớ chạy (đi qua đúng regex này).

## Chạy thử trên điện thoại / máy ảo (Android 9+)

1. Android Studio → mở thư mục `android` → chọn cấu hình **app** → Run ▶ (thiết bị phải bật Gỡ lỗi USB, hoặc dùng máy ảo).
2. Trong ứng dụng: **Trang chủ → Bật nhân vật**. Lần đầu sẽ mở màn hình "Hiển thị trên ứng dụng khác": bật cho ứng dụng, quay lại và bấm lại.
   Android 13+ hỏi thêm quyền thông báo (nên cho phép để thấy nút Chat / Hover / Thoát).
3. Tab **Nhân vật**: nhập tên (ví dụ `Enterprise`) → **Tải nhân vật**. Lần đầu cần mạng (chỉ gọi MediaWiki API).
4. Thử: chạm nhân vật 1–5 lần, nhấn giữ 1,5 s, kéo đi, chạm biểu tượng quà / nhẫn, bật Chatbot ở tab **Chatbot** (dán API Key rồi **Kiểm tra kết nối**).

## Build APK phát hành

```bat
cd android
gradle wrapper --gradle-version 8.10.2
build_apk.bat
```
APK nằm trong `android\dist\`. Chưa có `keystore.properties` thì ký bằng khoá debug (cài thử được). Muốn ký thật: sao chép
`keystore.properties.example` thành `keystore.properties`, tạo khoá bằng lệnh `keytool` ghi trong tệp mẫu (GIỮ KỸ tệp `.jks` + mật khẩu).
CI GitHub Actions: `.github/workflows/android.yml` (chạy toàn bộ test rồi build APK).

## Chạy kiểm thử

```bash
# 1) (Tuỳ chọn) sinh lại vector chuẩn từ mã Python — cần PyYAML, không cần PySide6
python MoeMoeSecretary/tools/export_golden_vectors.py               # ghi android/core/src/test/resources/golden_vectors.json
python MoeMoeSecretary/tools/verify_kotlin_persona.py android/core  # đối chiếu chữ persona, không cần Kotlin

# 2) Kotlin: cần JDK 17+ và Gradle 8.9+ (hoặc mở thư mục android/ bằng Android Studio)
cd android
gradle wrapper --gradle-version 8.10.2     # một lần, để có ./gradlew
./gradlew :core:test
```

## Đã có

| Thành phần | Tệp |
|---|---|
| Nhận diện mục thoại, Oath | `Models.kt`, `VoiceRules.kt` |
| Ghép trang phục ↔ nhóm thoại | `SkinMatch.kt` |
| Điểm tương tác, bậc, quà | `Affinity.kt` |
| Cài đặt + sanitize (khoá JSON giữ nguyên, bỏ `hover_hotkey`/`always_on_top`, thêm `overlay_position` và nhóm Chatbot) | `Settings.kt`, `JsonCoerce.kt` |
| Bố cục cửa sổ nhân vật bám sát nội dung (dp) | `Layout.kt` |
| Hệ hạt nghi thức trao nhẫn | `Particles.kt` |
| Focus Mode (thời gian) | `TimeUtil.kt` |
| Máy trạng thái tương tác thuần: đa nhấp 350 ms / đủ 5 nhấp chốt ngay, nhấn giữ → Pledge, điểm + hộp quà, nhẫn + nghi thức, thoại khi rảnh, Hover, Focus, đổi trang phục, điều phối chat | `InteractionEngine.kt`, `Interaction.kt` |
| Chatbot: tin nhắn + lịch sử theo tàu, cắt tỉa ngữ cảnh, chuẩn hoá vào/ra, system prompt, request/response, phân loại lỗi, vòng gọi API, kiểm tra kết nối | `ChatModels.kt`, `ChatbotEngine.kt`, `ChatProtocol.kt` |

`golden_vectors.json` (~280 KiB) được **tính bằng cách gọi đúng hàm Python**; mỗi test Kotlin đọc nó và đòi kết quả y hệt.
`Layout` và `Particles` kiểm tra bằng **bất biến** (Android cố ý khác desktop / dùng bộ sinh số khác). Hành vi chỉ có ở Android
(lịch sử theo tàu, lưu / đọc JSON) có test riêng trong `ChatSessionTest.kt`.

## `:data` — lớp dữ liệu (Android library)

| Thành phần | Tệp |
|---|---|
| Phân tích HTML Wiki (Jsoup, đối chiếu vector Python) | `WikiParsers.kt` |
| Gọi MediaWiki API: tìm tàu, câu thoại, trang phục, tải tệp (chỉ API; 403/Anubis → `AccessBlocked`, không thử lại, không vượt) | `WikiScraper.kt`, `Errors.kt` |
| Cache `ships/<Tàu>/…`, tải trước giọng nói có dấu mốc, dừng sau 3 lỗi mạng liên tiếp, nghỉ 120 ms giữa các tệp | `ShipCache.kt`, `AtomicFiles.kt` |
| Xử lý ảnh trang phục: cắt viền trong suốt, thu nhỏ theo mật độ điểm ảnh, lưu WebP | `ImageMath.kt` (thuần), `SkinImageProcessor.kt` (Android), `SkinImages.kt` |
| Cài đặt (DataStore) + gộp ghi 1,5 s + sao lưu JSON (mặc định không kèm API Key) | `SettingsStore.kt`, `DebouncedSaver.kt` |
| Lịch sử chat theo tàu, ghi nguyên tử, bỏ bản chụp cũ | `ChatHistoryStore.kt` |
| Client chat OkHttp: không theo chuyển hướng, timeout 6 s / 20 s, huỷ được giữa chừng | `ChatbotClient.kt` |
| Tải trước giọng nói bằng WorkManager (mạng không tính phí, pin không yếu) | `VoicePreloadWorker.kt` |

Kiểm thử JVM (không cần thiết bị): `.\gradlew.bat :data:testDebugUnitTest`. Wiki giả + chat chạy qua MockWebServer
(chat đi qua HTTPS thật với chứng chỉ tự ký); `golden_vectors.json` của `:core` được dùng chung.
Khác bản Python: User-Agent ghi rõ tên ứng dụng (không giả trình duyệt, không gửi `Sec-Fetch-*`), phát hiện trang Anubis trả về thay cho JSON.

## `:app` — ứng dụng (Jetpack Compose)

Một Activity, 6 tab: **Trang chủ** (quyền, bật / tắt nhân vật, Hover, ẩn / hiện, ngôn ngữ), **Nhân vật** (tên, trang phục trước / sau, kích thước,
độ trong suốt, lơ lửng, lật, đặt lại điểm), **Chatbot** (bật, Base URL, API Key, model, tên bạn, persona riêng, temperature, số tin ngữ cảnh,
kiểm tra kết nối), **Giọng & rảnh** (âm lượng, giọng riêng khi đổi đồ, thoại khi rảnh), **Công cụ** (Focus Mode, xuất / nhập cài đặt JSON),
**Lịch sử** (xem, xuất văn bản, xoá). Cài đặt ghi qua DataStore; dịch vụ nổi nhận thay đổi ngay nhưng KHÔNG để :app ghi đè điểm / quà / nhẫn / vị trí.
`allowBackup=false` để API Key không bị sao lưu lên đám mây. Chữ giao diện song ngữ ngay trong mã (`tr(vi, en)`); logic nhập liệu ở `UiLogic.kt` có test JVM.

## `:overlay` — cửa sổ nổi (Android library)

| Thành phần | Tệp |
|---|---|
| Máy trạng thái cảm ứng thuần (nhấp, nhấn giữ 1,5 s, kéo, hộp quà, nút chat / ⋯, kéo thả nhẫn, huỷ khi đa chạm / Hover) | `TouchStateMachine.kt` |
| Toán vị trí (điểm chân theo tỉ lệ màn hình, kẹp mép), bong bóng, công thức chuyển động | `Geometry.kt`, `BubbleMath.kt` |
| Chữ vi / en cho mọi thông báo và lỗi chat | `OverlayStrings.kt` |
| Chuyển `Effect` của engine thành lời gọi lên giao diện | `EffectDispatcher.kt` (`OverlayHost`) |
| Vẽ nhân vật + biểu tượng + khung đếm ngược; cửa sổ hiệu ứng toàn màn hình (kéo nhẫn, nghi thức) | `CharacterView.kt`, `FxView.kt`, `FxPainter.kt` |
| Bong bóng thoại, ô chat, phát giọng, nạp nhân vật | `SubtitleBubble.kt`, `ChatInputOverlay.kt`, `VoicePlayer.kt`, `ShipLoader.kt` |
| Keo dán + dịch vụ nền + thông báo + ô Quick Settings | `OverlayController.kt`, `OverlayService.kt`, `NotificationHelper.kt`, `HoverTileService.kt` |

Kiểm thử JVM: `.\gradlew.bat :overlay:testDebugUnitTest` (máy trạng thái cảm ứng, vị trí, bong bóng, chữ, điều phối effect).
Việc đã làm theo đặc tả: `TYPE_APPLICATION_OVERLAY`; `addView` trước `startForeground` (Android 15); thiếu quyền thì vẫn `startForeground`
rồi tách thông báo hướng dẫn và `stopSelf`; cửa sổ không nhận chạm và Hover Mode có `alpha <= 0.8` (Android 12+ mới cho chạm xuyên qua);
cửa sổ nhân vật bám sát nội dung, điểm chân cố định khi biểu tượng / đếm ngược hiện ra; vị trí lưu theo tỉ lệ nên xoay màn hình vẫn đúng chỗ;
dừng hiệu ứng khi tắt màn hình / tiết kiệm pin / máy nóng.
Khác đặc tả: Android chỉ hiện tối đa **3 nút** trên một thông báo nên có Chat, Hover, Thoát (các lệnh còn lại gửi qua `OverlayIntents`);
số hạt tối đa theo mã thật (260), không phải 180.
:app cần: xin quyền `POST_NOTIFICATIONS`, mở `OverlayIntents.overlayPermissionIntent`, gọi `OverlayIntents.start`, đọc `OverlayLauncher.EXTRA_ROUTE`.

## InteractionEngine — cách host dùng

Không có đồng hồ, luồng hay Android bên trong: mọi sự kiện nhận thời điểm đơn điệu `now` (ms, `SystemClock.elapsedRealtime()`) và
trả về `List<Effect>` để service thực thi (`Say`, `PlayAudio`, `SetIcons`, `StartCeremony`, `Save`, `CallChat`...).
Hẹn giờ: host gọi `nextWakeupMs()` rồi `onTick(now)` đúng lúc đó. Chuỗi thông báo là `Notice` (host ánh xạ sang `strings.xml`).
Hành vi tương ứng `controller.py`; không port: phím tắt, khay hệ thống, `config.yaml` watcher, hộp thoại Qt.

## Chatbot — làm theo đặc tả

- **Chỉ chuẩn OpenAI `/chat/completions`** (OpenAI, Groq, OpenRouter...). Dùng khoá Gemini: Base URL
  `https://generativelanguage.googleapis.com/v1beta/openai`, model ví dụ `gemini-2.5-flash`.
- **Cài đặt** (tên khoá JSON): `chatbot_enabled`, `chat_endpoint` (https, mặc định `https://api.openai.com/v1`), `chat_api_key`,
  `chat_model` (mặc định `gpt-4o-mini`), `chat_system_prompt` (≤ 2000 ký tự, nối vào cuối persona), `chat_temperature` (0–2, mặc định 0,9),
  `chat_history_limit` (2–100 tin ngữ cảnh, mặc định 20), giữ `chat_user_name`. Đã **bỏ** `chat_provider` và `chat_voice`.
- **Tin nhắn:** `role` (`user`/`assistant`), `content`, `timestamp` (ms), `shipName`, `skinName`. Lịch sử khoá theo **tên tàu**
  (`ships/<tên>/chat_history.json`, tối đa 5000 tin) nên đổi trang phục không mất hội thoại.
- **System prompt:** tên tàu, trang phục hiện tại, bậc Affinity, đã / chưa kết hôn, `vi`/`en`, câu thoại mẫu lấy từ Wiki, chỉ dẫn riêng của người dùng.
- **Lỗi** phân loại: `no_key, bad_key, quota, quota_day, network, timeout, model, server, blocked, empty, region, endpoint, generic`.
  Tự thử lại **một** lần khi 500/502/503/504; huỷ được trước mỗi lần gửi; nút "Kiểm tra kết nối API" = `ChatProtocol.checkConnection`.
- **Không còn** (so với bản Python): Gemini native, bộ nhớ dài hạn tự tóm tắt, thẻ cảm xúc `[shy]`…, chọn voice theo cảm xúc.
- Vector Chatbot = hàm Python gốc (mẫu thoại, phân loại lỗi HTTP, dựng request, vòng thử lại) + **bản tham chiếu dựng trên output của Python**
  trong `export_golden_vectors.py` cho phần theo đặc tả (persona, cắt ngữ cảnh, chuẩn hoá). Nếu persona Python đổi, exporter dừng vì `assert`.

## Điểm lệch khác giữa đặc tả và mã nguồn trong .zip — mã nguồn được ưu tiên

1. **Hạt:** đặc tả ghi 180 hạt / 2,8 s / phát 45% đầu; mã thật là `MAX_PARTICLES=260`, `CEREMONY_S=3.8`, có hạt "duy trì" khi giữ giọng nói.
2. **Bố cục:** `overlay_layout.py` trong .zip vẫn dùng `TOP_PAD` cố định và chỉ có 2 biểu tượng (nhẫn, quà); không có "bản cập nhật" có nút Chat
   trong hàng biểu tượng. `Layout.kt` là thiết kế mới theo yêu cầu bám sát nội dung (nhẫn → quà → chat, xếp từ dưới lên, điểm chân cố định).

## Cần làm tiếp (theo thứ tự)

1. Sửa lỗi biên dịch / hành vi sau lần chạy thử đầu tiên trên thiết bị; bật `isMinifyEnabled` khi đã ổn (cần quy tắc giữ lại cho Jsoup / kotlinx.serialization).
2. Màn hình chọn nhân vật có ảnh, danh sách trang phục có xem trước; bộ quy tắc R8; ký bản phát hành bằng CI.
