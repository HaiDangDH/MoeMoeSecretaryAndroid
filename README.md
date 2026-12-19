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

## Đợt sửa 8 (Dịch lời thoại — bước A: lấy chữ Nhật từ Wiki + lược đồ 3) — đã chạy thử phần thuần trong sandbox; người dùng xác nhận build + test xanh

**Cấu trúc thật của trang Quotes** (đọc từ `Nagato_Quotes.json`, `Enterprise_Quotes.json`; đã đưa vào `data/src/test/resources/quotes/`):
- Một `div.tabber` có 3 `div.tabber__panel` (English / Chinese / Japanese Server). Mỗi panel gồm các `<section>` = một trang phục (7 với Nagato, 11 với Enterprise): `<h3>` + bảng `wikitable alshipquote` có cột Event | VO | Transcription.
- Ô Transcription: nhóm Anh `<span lang="en">…</span>`; nhóm Trung `<span lang="zh">…</span>`; nhóm Nhật `<span lang="ja">…</span>`. Ở nhóm Trung / Nhật, một số dòng (Nagato: 27 / 53, Enterprise: 97 / 42) có BẢN DỊCH ANH nối ngay trong cùng ô: `<span lang="ja">…</span><hr/><span lang="en">…<sup class="reference">…</sup></span>`. Vậy "ô tiếng Nhật kèm tiếng Anh" là có thật, và tách được theo `<hr>` / span / chữ viết.
- Có `<br/>` NGAY TRONG span tiếng Nhật (Enterprise, Self Introduction): hai đoạn Nhật được nối liền, không chèn dấu cách.
- Dòng "Additional Voice Line N" có chú thích điều kiện tiếng Anh nằm TRONG span `ja`: `(Sortie with Mutsu) 陸奥、…`. Bị bỏ khỏi `text_ja` (bản Anh vẫn giữ nguyên chú thích).
- Có dòng tiếng Nhật chỉ toàn Hán tự (Nagato: "長門型戰艦一番艦·長門"): một mình nó trông như tiếng Trung, nên ngôn ngữ được quyết định theo CẢ NHÓM (có kana ở ≥ 1/4 số đoạn CJK → Nhật). Bản Anh của Enterprise có "ー" (dấu kéo dài katakana) và tên người vẽ bằng Hán tự: không bị nhầm.
- Số dòng giữa các nhóm KHÔNG bằng nhau (Nagato: Anh 120, Trung 119, Nhật 119; Enterprise: 163 / 162 / 162): "Gift Description Valentine's 2020 / 2021" chỉ có ở bản Anh, "… 2019" (Enterprise: 2018) chỉ có ở bản Nhật / Trung. Ghép theo (trang phục, sự kiện, thứ tự) nên 2 dòng Anh đó không có `text_ja` (Nagato 118/120, Enterprise 161/163) và dòng Nhật thừa bị bỏ.
- GỐC của lỗi tên nhóm lặp đôi ("Default Skin Default Skin"): tiêu đề là `<h3>Default Skin<mw:editsection …>Default Skin</mw:editsection></h3>` — thẻ tên `mw:editsection`, không phải class `.mw-editsection` nên bộ lọc cũ không bỏ được. `headingText` nay bỏ cả thẻ này; `SkinMatch.collapseRepeated` giữ làm lớp phòng thủ (cache cũ, trang khác).

**Thay đổi**
- `:core` `Models.kt`: `SCHEMA_VERSION = 3`, `JAPANESE_SCHEMA_VERSION = 3`, `Quote.textJa` (khoá JSON `text_ja`; vắng / null = chưa có). File lược đồ 2 vẫn đọc được (`version` giữ 2 → `needsJapaneseRefresh()`).
- `:core` `QuoteLanguages.kt` (thuần): `ScriptLang` (nhận diện theo chữ viết, không theo thứ tự nhóm; `classify` từng đoạn, `classifyGroup` cả nhóm, `stripLeadingNotes`, `joinSegments`), `QuoteGroups.build`, `QuoteMerge.attachJapanese` (khoá = tên trang phục chuẩn hoá + tên sự kiện chuẩn hoá + số thứ tự lần xuất hiện; tên trang phục lệch nhẹ giữa các nhóm thì ghép theo từ ngữ), `ShipData.withJapanese(groups)` (luôn nâng lên lược đồ 3, kể cả khi trang không có nhóm Nhật, để không tải lại mãi).
- `:data` `WikiParsers`: `parseQuoteGroups(html)` trả TẤT CẢ nhóm ngôn ngữ (ranh giới nhóm: đổi tab `.tabber__panel` hoặc gặp lại tên trang phục), `parseQuotesWithJapanese(html)`. `parseQuotes` giữ nguyên hành vi (vẫn là nguồn bản Anh + âm thanh).
- `WikiScraper.fetchShip` nay trả quotes có `textJa`. `WikiScraper.fetchQuoteGroups(wikiTitle)`: tải lại ĐÚNG trang `<Tàu>/Quotes` (một yêu cầu `/w/api.php`, không ảnh / âm thanh).
- `ShipCache.ensureJapanese(ship, fetchGroups)`: ship.json lược đồ < 3 → gọi `fetchGroups` một lần → ghép → ghi nguyên tử; đã lược đồ 3 thì không đụng tới mạng; lỗi mạng thì không ghi gì (lần sau thử lại). **Chưa có nơi nào gọi hàm này**: bước C gọi khi người dùng bật vi / ja.

**Test mới (Kotlin thuần)**: `QuoteLanguagesTest` (:core, 17 ca + 1 ca JSON lược đồ 3), `JapaneseQuotesTest` (:data: Nagato + Enterprise thật, đổi thứ tự tab, `<br>`, `<sup>`, `mw:editsection`, ranh giới tab, làm mới cache cũ), thêm 1 ca vào `WikiScraperTest` (chỉ hỏi trang Quotes, chỉ qua api.php). Test hiện có (vector Python, persona, scraper) không bị sửa.

**Đã kiểm chứng ở đâu**: trong sandbox đã biên dịch bằng `kotlinc 2.1.10` các tệp thuần (`Models`, `PyText`, `SkinMatch`, `QuoteLanguages`, `WikiParsers` + Jsoup 1.18.1 dựng từ mã nguồn) và chạy: 17 ca của `QuoteLanguagesTest`, 11 ca phân tích của `JapaneseQuotesTest` trên HTML thật, và 3/3 vector Python của `parseQuotes`. **Chưa chạy**: Gradle, Android, kotlinx.serialization, OkHttp / MockWebServer → các ca `oldFilesStillDecodeAndTextJaUsesTheSnakeCaseKey`, 4 ca làm mới cache, `fetchQuoteGroupsAsksOnlyForTheQuotesPageThroughTheApi` và việc biên dịch `ShipCache` / `WikiScraper` mới chỉ được đọc tĩnh.

**Bạn kiểm tay**: (1) `./gradlew :core:test :data:testDebugUnitTest --continue`. (2) Thêm một tàu CHƯA có trong cache; mở `files/ships/<Tàu>/ship.json` (`adb shell run-as com.moemoesecretary.android cat files/ships/Nagato/ship.json`): `"version": 3` và mỗi câu có `"text_ja"` (trừ vài dòng chỉ có ở bản Anh).

## Đợt sửa 9 (Dịch lời thoại — bước B: dịch vụ dịch + cache bản dịch) — người dùng xác nhận build + test xanh (Gradle)

**Chưa có giao diện / cài đặt** (đó là bước C): chưa nơi nào trong :app gọi `engine.startTranslation`, nên bước này kiểm bằng test, không có cách thử tay trên điện thoại. Các khoá cài đặt (`quote_language`, `translate_*`), `Pronouns.resolve`, `displayText` đều thuộc bước C; ở đây cặp xưng hô là tham số của `startTranslation`.

**`:core` (thuần)**
- `TranslationCache.kt`: `PronounPair`, `TextHash` (FNV-1a 64 bit trên UTF-8), `TranslationKeys` (khoá `trang phục|sự kiện|số thứ tự`, đếm theo cặp đã chuẩn hoá như `QuoteMerge`), `TranslationCache` (mỗi mục: băm chữ Nhật `h`, bản dịch `vi` hoặc null = đã bỏ cuộc, cặp xưng hô lúc dịch `p`, số lần hỏng `t`; đầu tệp lưu `pair` = cặp hiệu lực của lượt dịch gần nhất; `revision` tăng theo mỗi thay đổi), `TranslationLookup` (tra bản dịch theo ĐỊNH DANH đối tượng `Quote` của `ship.quotes`; bước C dùng cho `displayText`).
- Tệp `translations_vi.json` (do host ghi ở `ships/<Tàu>/`): `{"version":1,"pair":"em|anh","entries":{"Default|Login|0":{"h":"…","vi":"…","p":"em|anh","t":0}}}`. Tệp thiếu / hỏng / sai phiên bản -> coi như chưa dịch; mục sai dạng bị bỏ riêng từng mục. Chữ Nhật đổi (băm khác) -> mục đó dịch lại.
- `TranslationText.kt`: `TranslationPrompts` (system prompt tiếng Việt: tên tàu; nguồn chính là `ja`, `en` chỉ tham khảo; dịch sát nghĩa; cặp xưng hô + 3 câu mẫu, CHỈ áp giữa tàu và người chơi; giữ "..." và ký hiệu; tên riêng nhất quán theo dạng Latin của bản Anh; chỉ trả mảng JSON `[{"i":0,"vi":"..."}]`), `TranslationParser` (bỏ code fence và lời dẫn, gỡ đối tượng bọc ngoài, giữ các mục đầy đủ của phản hồi bị cắt, chỉ số dạng chuỗi / số thực, `{` `}` trong chuỗi, trùng chỉ số lấy mục đầu), `TranslationBatches` (lô ≤ 30 dòng và ≤ 2500 ký tự Nhật).
- `TranslationJob.kt`: `TranslationPlanner` (chọn dòng cần dịch; dòng KHÔNG có `text_ja` bị bỏ, giữ tiếng Anh) và `TranslationJob` — máy trạng thái thuần của một lượt: thiếu mục -> gửi lại RIÊNG các mục thiếu một lần, vẫn thiếu thì bỏ cuộc; lô bị chặn (`blocked` / `empty`) -> tách đôi lô để cô lập dòng gây chặn, dòng đơn bị chặn thì bỏ cuộc (`t` = 2, không tự thử lại); `quota` lùi 8 s / 20 s / 45 s rồi dừng; `timeout` / `network` / `server` lùi 2 s / 6 s rồi dừng; `no_key` / `bad_key` / `quota_day` / `region` / `model` / `endpoint` / `generic` dừng ngay; có ngân sách số lần gọi (6 × số lô + 20) để không quay vòng mãi. Thời gian chờ nằm trong `delayMs` của lệnh gọi (engine không có đồng hồ riêng).
- Chế độ `TranslateMode`: `NORMAL` (chỉ dòng chưa dịch; có dòng đã dịch bằng cặp xưng hô KHÁC thì KHÔNG gọi API mà báo `STALE` để giao diện hỏi "Dịch lại?"), `REDO_STALE` (dịch lại dòng cặp cũ + dòng đã bỏ cuộc), `REDO_ALL` (mọi dòng trong phạm vi).
- Dòng quà Valentine ("Gift Description Valentine's …", mọi sự kiện có chữ "valentine") KHÔNG bao giờ được dịch ở mọi chế độ: ứng dụng không dùng tới (`TranslationPlanner.isUnusedEvent`).
- Phạm vi `TranslateScope`: `CURRENT_SKIN` = nhóm của trang phục đang mặc + nhóm Default, bỏ thoại "sau kết hôn" khi chưa kết hôn / chưa mặc Oath Skin; `WHOLE_SHIP` = mọi dòng.
- `Interaction.kt`: `TranslateCall`, `Effect.CallTranslate`, `Effect.CancelTranslate`, `Effect.SaveTranslations(shipName)`, `Effect.TranslateProgress(status)`.
- `InteractionEngine`: `startTranslation(scope, selfPronoun, userPronoun, mode)`, `onTranslateReply(requestId, raw)`, `onTranslateError(requestId, error)`, `cancelTranslation()`, `translations()`, `translationStatus` (`IDLE / RUNNING / DONE / CANCELLED / FAILED / STALE / NOTHING` kèm `done / total / skipped`, `errorKind / errorStatus / errorModel`, `oldPair / newPair`). Chỉ một lượt tại một thời điểm (gọi khi đang chạy thì bỏ qua); phản hồi của lượt đã huỷ / đã đổi tàu bị bỏ qua theo `requestId`; đổi tàu hoặc `shutdown()` huỷ lượt đang chạy; phần đã dịch được ghi sau mỗi lô (huỷ giữa chừng không mất). Tham số mới `translationsFor` đứng TRƯỚC `sessionFor` (để cú pháp lambda cuối `InteractionEngine(s, rnd, clock) { ... }` của mọi nơi gọi hiện có vẫn đúng); host phải giữ MỘT `TranslationCache` cho mỗi tàu.

**`:data`**: `TranslationStore` (`load` / `save(shipName, revision, json)` / `delete`, ghi nguyên tử, bản chụp cũ hơn bản đã ghi thì bỏ), `ChatbotClient.translate(call)` (chờ `delayMs` huỷ được rồi gọi `ChatProtocol.generate` với `maxTokens` + nhiệt độ 0,3 của lệnh dịch; lỗi phân loại như chat).

**`:overlay`**: `OverlayHost` thêm `callTranslate` / `cancelTranslate` / `saveTranslations` / `translateProgress`; `OverlayController` nạp `translations_vi.json` cùng lúc nạp lịch sử chat, chạy lô dịch ở coroutine nền, ghi ở luồng IO.

**Test mới**: `TranslationTest` (:core, 43 ca: băm, khoá, cache + tệp hỏng, bộ đọc JSON, prompt, chia lô, kế hoạch, máy trạng thái, engine), `TranslationStoreTest` + 3 ca `translate` trong `ChatbotClientTest` (:data), `OverlayLogicTest` cập nhật cho 4 Effect mới. Test hiện có không bị sửa nội dung.

**Đã kiểm chứng ở đâu**: trong sandbox đã biên dịch TOÀN BỘ `:core` main (với bản giả tối thiểu của `kotlinx.serialization.json`, chỉ dùng trong sandbox) và chạy 42 ca `TranslationTest` + 54 ca `InteractionEngineTest` + 75 ca cũ khác (ChatMemory, ChatSession, Chat, Affinity, SkinMatch, VoiceAndOath, Layout...) = xanh; 1 ca cũ (`ProgressEditorTest.theResultSurvivesSanitizeAndIsIdempotent`) không chạy được vì `Settings.encode` bị giả. **Chưa chạy**: Gradle, OkHttp / MockWebServer (`ChatbotClientTest`), `TranslationStoreTest`, và biên dịch `:data` / `:overlay` (đã đọc tĩnh, đối chiếu chữ ký API).

**Bạn kiểm**: `./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest` rồi gửi log nếu đỏ.

## Đợt sửa 10 (Dịch lời thoại — bước C: cài đặt + xưng hô + giao diện + hiển thị) — người dùng xác nhận build + tính năng dịch chạy ổn trên thiết bị

**Khoá cài đặt mới** (chỉ có ở Android; không có vector Python nên nằm trong bộ lọc `androidOnlyKeys` của `SettingsTest`, cạnh `overlay_position`):
- `quote_language`: `"en"` (mặc định) | `"vi"` | `"ja"`; không phân biệt hoa thường; giá trị lạ / sai kiểu -> `"en"`.
- `translate_self_pronoun` (tàu tự xưng, mặc định `"em"`; rỗng / sai kiểu -> `"em"`), `translate_user_pronoun` (tàu gọi người dùng; rỗng = dùng `chat_user_name`).
- `translate_ship_pronouns`: `{ "<Tên tàu trên Wiki>": {"self": "...", "user": "..."} }` ghi đè theo từng tàu (khoá = tên tàu như khoá của `interactionCounts`). Làm sạch: chuỗi gom mọi khoảng trắng / xuống dòng thành một dấu cách, cắt ≤ 24 ký tự Unicode (không cắt đôi emoji); trường rỗng hoặc sai kiểu bị bỏ; mục không phải đối tượng / khoá rỗng / cả hai trường rỗng bị bỏ; tối đa 200 tàu (mục rỗng không chiếm chỗ). Xuất / nhập JSON mang theo cả bốn khoá (không cần mã riêng).

**`:core` (thuần)**
- `Pronouns.kt`: `resolve(settings, tàu)` -> `PronounPair`; MỖI trường độc lập: ghi đè của tàu -> giá trị chung -> mặc định (tự xưng `em`; gọi người dùng = `chat_user_name`, tên người dùng giữ nguyên độ dài, không cắt 24 như từ xưng hô). Khoá ghi đè khớp đúng trước, rồi khớp không phân biệt hoa thường / dấu cách. `withOverride(settings, tàu, giá_trị)` đặt / xoá / sửa đúng mục (không tạo mục trùng khi khoá cũ viết khác hoa thường). `clean`, `SELF_PRESETS` (em, tôi, tớ, ta, mình), `USER_PRESETS` (anh, chị, cậu, bạn, chỉ huy).
- `QuoteDisplay.displayText(quote, ngôn ngữ, bản dịch)`: `vi` = bản dịch, thiếu / rỗng thì tiếng Anh; `ja` = `text_ja`, thiếu / rỗng thì tiếng Anh; còn lại = `quote.text` như cũ.
- `InteractionEngine`:
  - `displayText(quote)`: chữ theo `quote_language` (bản dịch tra bằng `TranslationLookup`, dựng lại khi đổi danh sách câu hoặc đối tượng cache của tàu). Quote phải là đối tượng của `ship.quotes` (engine chỉ phát các đối tượng đó).
  - `needsJapanese()` (đang chọn vi / ja mà `ship.json` còn lược đồ cũ) và `updateShip(ship)` (thay dữ liệu tàu đang hiển thị bằng bản vừa ghép chữ Nhật; giữ trang phục / nhóm thoại).
  - **Dịch lười** (`autoTranslate`, chỉ khi `quote_language = vi`, đã có API Key, tàu đã có chữ Nhật): chạy `startTranslation(CURRENT_SKIN, cặp từ Pronouns.resolve, NORMAL)` khi nạp tàu, đổi trang phục, vừa bật "Việt" (hoặc vừa có API Key khi đang ở "Việt"), `updateShip`. Chế độ NORMAL nên **đổi cặp xưng hô KHÔNG tự dịch lại**, chỉ báo `STALE`. Đang có lượt trang phục chạy thì đổi trang phục sẽ hẹn làm lại MỘT lần sau khi xong (lượt cả tàu đã bao trùm nên không hẹn); huỷ / lỗi thì bỏ hẹn.
  - `translateScope`: phạm vi của lượt gần nhất; nút "Dịch lại?" (REDO_STALE) không gửi phạm vi thì host dùng đúng phạm vi này.

**`:overlay`**
- `OverlayController.say` hiện `engine.displayText(quote)` (MỌI chữ lời thoại đều đi qua `Effect.Say`: chạm, rảnh, chào, Pledge, giữ, đổi đồ...). `BubbleMath.readLength`: thời gian hiện tính theo chính chữ đang hiển thị, mỗi ký tự Nhật / Trung / toàn chiều rộng tính gấp 2.
- Tải chữ Nhật (`fetchJapanese`): khi chọn vi / ja (hoặc nạp tàu khi đang ở vi / ja) mà `ship.json` lược đồ < 3 -> `ShipCache.ensureJapanese` qua `WikiScraper.fetchQuoteGroups` ở luồng IO (một yêu cầu, không ảnh / giọng) -> `engine.updateShip`. Lỗi: hiện thông báo mạng / Wiki một lần, không tự thử lại cho tới khi đổi ngôn ngữ hoặc bấm Dịch.
- Lệnh `ACTION_TRANSLATE` (extras: phạm vi, chế độ, tự xưng, gọi người dùng — `TranslateRequest.parse`) và `ACTION_CANCEL_TRANSLATE`; `OverlayIntents.sendTranslate / sendCancelTranslate`. Bấm Dịch khi tàu còn lược đồ cũ thì tải chữ Nhật trước rồi mới dịch.
- `OverlayRuntime.translation` (`StateFlow<TranslationStatus>`): :app đọc tiến độ / lỗi / STALE; dịch vụ tắt -> IDLE. `OverlayStrings.translation(status, ngôn ngữ)` + `pairLabel`.

**`:app`**: tab "Giọng & lời thoại" (trước là "Giọng & rảnh"), tệp mới `TranslateUi.kt`: ba nút Anh / Việt / Nhật; xưng hô chung (hai ô + mẫu chọn nhanh); "Xưng hô riêng cho tàu này" (công tắc, hai ô, dòng "Đang hiệu lực", nút "Xoá ghi đè"); "Dịch lời thoại sang tiếng Việt" (cảnh báo tốn hạn mức + nội dung được gửi tới nhà cung cấp + cần API Key; nút trang phục hiện tại / cả tàu / "Dịch lại…" (REDO_ALL, hỏi phạm vi); thanh tiến độ + nút huỷ; lỗi; hỏi "Dịch lại?" khi STALE với "Giữ bản dịch cũ"). Việc dịch chạy trong engine của dịch vụ nổi nên **cần bật nhân vật** (giao diện báo nếu chưa bật / chưa có API Key). `UiLogic` có thêm các hàm thuần (`translateAvailability`, `canStartTranslation`, `progressFraction`, `showStalePrompt`, `generalPronouns`, `shipOverride`). Các thành phần dùng chung của `Screens.kt` (`tr`, `Page`, `Section`, `SwitchRow`, `Field`, `Confirm`) đổi `private` -> `internal`.

**Lưu ý thiết kế**
- Cặp xưng hô được lưu dạng `"tự xưng|gọi người dùng"` trong cache bản dịch; nếu người dùng gõ ký tự `|` vào từ xưng hô thì chỉ phần HIỂN THỊ ("em / anh") tách ở dấu `|` đầu tiên (so sánh "đã đổi cặp" vẫn đúng trừ trường hợp hai cặp khác nhau cho ra cùng chuỗi, rất hiếm).
- Lịch sử chat và câu thoại mẫu trong persona giữ nguyên tiếng Anh (bước D mới thêm `pronounPart`).
- Tự dịch lười khi chưa có API Key thì im lặng (không báo lỗi `no_key` mỗi lần đổi trang phục); nút bấm tay vẫn báo lỗi bình thường.

**Test mới (Kotlin thuần)**: `PronounsTest` (:core, 18 ca: sanitize bốn khoá kể cả `translate_ship_pronouns`, `resolve` đủ tổ hợp, `withOverride`, mẫu chọn nhanh), `QuoteDisplayTest` (4 ca), `QuoteLanguageEngineTest` (18 ca: `displayText`, `needsJapanese`, `updateShip`, dịch lười, hẹn làm lại, huỷ / lỗi, chỉ hỏi khi đổi xưng hô), `TranslateUiTest` (:overlay, 8 ca: `TranslateRequest`, chữ trạng thái, thời gian đọc), thêm 5 ca vào `UiLogicTest` (:app), 3 ca vào `SettingsBackupTest` (:data), 1 ca dùng codec thật vào `SettingsTest`; bộ lọc `androidOnlyKeys` trong `SettingsTest`. Test hiện có (vector Python, persona) không bị sửa nội dung.

**Đã kiểm chứng ở đâu**: trong sandbox đã biên dịch TOÀN BỘ `:core` main (bản giả tối thiểu của `kotlinx.serialization.json`, chỉ dùng trong sandbox) và chạy 216 ca xanh (gồm 40 ca mới + `TranslationTest` + `InteractionEngineTest` + `AndroidRegexTest`...); các tệp thuần của `:overlay` (`BubbleMath`, `OverlayStrings`, `TranslateRequest`, `EffectDispatcher`, `TouchStateMachine`) biên dịch cùng `OverlayLogicTest` / `TouchStateMachineTest` / `TranslateUiTest` = 43 ca xanh; `UiLogic` + `UiLogicTest` = 14 ca xanh. 8 ca KHÔNG chạy được trong sandbox vì gọi codec thật `Settings.encode / toJsonObject` (bị giả bằng `TODO()`): `SettingsTest` (`defaultsMatchPython`, `sanitizeMatchesPythonForEveryCase`, `sanitizeIsIdempotent`, `encodeDecodeRoundTrip`, `chatProviderRulesAndSwitching`, `chatSettingsFeedTheApiClient`, `translateSettingsKeepTheirJsonKeysAndSurviveTheRealCodec`) và `ProgressEditorTest.theResultSurvivesSanitizeAndIsIdempotent` — bạn chạy giúp. **Chưa biên dịch / chạy**: Gradle, `OverlayController`, `OverlayRuntime`, `TranslateUi.kt`, `Screens.kt` (chỉ đọc tĩnh), `SettingsBackupTest`.

**Bạn kiểm**
1. `./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest --continue`; gửi log nếu đỏ (đặc biệt biên dịch `:overlay` / `:app`).
2. Tàu cũ (ship.json lược đồ 2) -> chọn **Nhật**: bong bóng hiện chữ Nhật sau vài giây (tải một lần); `ship.json` có `"version": 3` + `text_ja`. Thêm một tàu MỚI: `ship.json` có `text_ja` ngay.
3. Điền API Key (tab Chatbot), bật nhân vật, chọn **Việt**: trang phục đang mặc tự dịch, tab "Giọng & lời thoại" chạy "Đang dịch… X/Y dòng"; chạm nhân vật: bong bóng hiện tiếng Việt (dòng chưa dịch hiện tiếng Anh). Đổi trang phục: trang phục mới được dịch tiếp.
4. Bấm **Huỷ dịch** giữa chừng: báo "Đã huỷ ở X/Y", phần đã dịch vẫn hiện sau khi thoát và bật lại nhân vật; tắt mạng vẫn đọc được bản dịch cũ.
5. Đổi xưng hô chung / riêng rồi lưu: KHÔNG tự dịch lại; đổi trang phục (hoặc bấm Dịch) -> hiện "Cách xưng hô đã đổi (em / anh → tớ / cậu)... Dịch lại?"; "Dịch lại" chỉ dịch các dòng cặp cũ, "Giữ bản dịch cũ" ẩn câu hỏi. "Xoá ghi đè" đưa tàu về xưng hô chung.
6. Tắt dịch vụ: nút Dịch mờ + báo "Hãy bật nhân vật"; bỏ API Key: báo thiếu key. Dòng bị nhà cung cấp chặn vẫn hiện tiếng Anh ("không dịch được" trong kết quả).
7. Kiểm bước B qua giao diện này: "Dịch cả tàu" (nhiều lô), "Dịch lại…" (hỏi phạm vi), lỗi key sai (thông báo như lỗi chat).
8. Xuất / nhập JSON: có đủ bốn khoá mới; giá trị bẩn (`"quote_language": "fr"`) nhập vào ra `en`.

## Đợt sửa 11 (Dịch lời thoại — bước D: xưng hô cho chatbot) — đã chạy thử phần lõi trong sandbox, CHƯA chạy Gradle

Chatbot dùng cùng cặp xưng hô hiệu lực với bản dịch lời thoại (`Pronouns.resolve(settings, tàu)`: ghi đè của tàu -> chung -> mặc định).
- `ChatbotEngine.pronounPart(selfPronoun, userPronoun)`: mục `## Cách xưng hô khi nói tiếng Việt` — tự xưng là "…", gọi người dùng là "…"; nêu rõ ưu tiên hơn quy tắc 2 của persona ("Gọi người dùng là ...") và cách xưng hô trong câu thoại mẫu. **`buildPersona` KHÔNG sửa** (persona vẫn khớp vector Python).
- `ChatbotEngine.systemPrompt(persona, longTerm, userName, pronouns: PronounPair? = null)`: persona + (nếu `pronouns` khác null) phần xưng hô + (nếu có) ký ức dài hạn, nối bằng dòng trống. `pronouns = null` (mặc định) cho đúng kết quả cũ, nên mọi nơi gọi / test cũ không đổi.
- `InteractionEngine` (nơi ghép system prompt của lượt chat): truyền cặp xưng hô khi chat trả lời bằng tiếng Việt (`language != "en"`); chat tiếng Anh không có mục này. **Không phụ thuộc `quote_language`**: cặp xưng hô áp dụng cho chat kể cả khi lời thoại đang hiện tiếng Anh. Muốn chỉ áp dụng khi `quote_language = "vi"` thì đổi điều kiện ở một dòng trong `InteractionEngine` (xem chú thích "Cặp xưng hô hiệu lực").
- Lưu ý hành vi: với người chưa đụng tới cài đặt xưng hô, chat tiếng Việt nay mặc định xưng "em" và gọi người dùng bằng `chat_user_name`.

**Test mới**: `ChatPronounTest` (:core, 7 ca): nội dung `pronounPart`; `systemPrompt` không xưng hô y hệt cũ; thứ tự persona -> xưng hô -> ký ức; prompt chat của engine mang cặp hiệu lực (chung / theo tàu / tàu khác không ảnh hưởng); persona nguyên vẹn (so với `buildPersona`) và chat tiếng Anh không có mục xưng hô; ký ức vẫn ở cuối. Test persona / vector hiện có giữ nguyên và vẫn xanh trong sandbox.

**Đã kiểm chứng ở đâu**: `:core` biên dịch đủ, 223 ca xanh trong sandbox (gồm 7 ca mới); 8 ca còn lại là các ca dùng codec thật như ở đợt 10 (bị giả bằng `TODO()` trong sandbox). **Chưa chạy**: Gradle (`:data`, `:overlay`, `:app` không đổi nhưng bạn chạy lại bộ test như thường lệ).

**Bạn kiểm**
1. `./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest --continue`.
2. Bật chatbot (tab Chatbot, có API Key), đặt xưng hô chung "tớ / cậu", chat với một tàu bằng tiếng Việt: tàu xưng "tớ", gọi bạn là "cậu". Đặt xưng hô riêng cho tàu đó ("ta / ngươi"): tàu đó đổi theo, tàu khác vẫn theo xưng hô chung.
3. Chat tiếng Anh (đổi ngôn ngữ giao diện sang English): không còn mục xưng hô tiếng Việt trong lời tàu.

## Đợt sửa 12 (Màn hình decor — bước 1–2: chốt cách nối engine, cờ decor, "Task Complete") — người dùng xác nhận `:core:test` xanh

Thiết kế: `Thiết kế màn hình decor - Moe Moe Secretary (Android).md` (18/12/2026). Đợt này làm hai bước đầu của thứ tự đề xuất; chưa có giao diện.

**Bước 1 — :overlay và :app liên lạc thế nào (đã đọc xong)**
- Engine nằm trong `OverlayController` (`internal`, tạo ở `start()`), chạy trong `OverlayService` — cùng tiến trình với `:app`, trên luồng chính. Hiện `:app` chỉ chạm tới dịch vụ qua `OverlayIntents` (lệnh một chiều), `OverlayRuntime` (StateFlow công khai) và DataStore (`SettingsStore.shared`); không có đường nào gọi engine.
- `OverlayController.onExternalSettings` đã giữ điểm / quà / nhẫn / vị trí của engine khi `:app` ghi cài đặt, nên mục "`:app` không ghi đè điểm, quà, nhẫn" đã đúng sẵn.
- Mọi `Effect` (chữ, giọng, hẹn giờ, ghi) do controller thực thi; `say()` bỏ câu khi `visible = false`.

**Cách nối đã chọn (làm ở bước 3 và 5): "cầu decor" trong :overlay**
- Controller vẫn là nơi DUY NHẤT thực thi `Effect`: một engine, một `VoicePlayer`, một đường ghi. `:overlay` thêm một đối tượng công khai (tên dự kiến `DecorBridge`): StateFlow cho giao diện decor (ảnh nhân vật, tên bộ, chữ phụ đề) và các lệnh `enter()`, `exit()`, `tap()`, `longPress()`, đổi bộ. Controller đăng ký vào cầu khi `start()`, gỡ khi `destroy()`.
- Vào decor: Activity bảo đảm dịch vụ đang chạy rồi gọi `enter()` → `engine.decor = true`; cửa sổ nhân vật nổi, hiệu ứng và bong bóng tạm ẩn bằng một cờ RIÊNG (`decorOn`, không đụng `visible`, để khôi phục đúng trạng thái người dùng đã chọn); `say()` chuyển chữ sang cầu thay vì bong bóng. Ra: làm ngược lại.
- Activity là chủ của "đang decor": đóng thật (`isFinishing`) thì gọi `exit()`; dịch vụ chết (`OverlayRuntime.state.running = false`) thì Activity tự thoát.
- Hệ quả: decor cần dịch vụ nổi đang chạy, mà dịch vụ cần quyền "Hiển thị trên ứng dụng khác" → thiếu quyền thì decor hướng dẫn cấp quyền như tab chính.

**Bước 2 — đã làm**
- `VoiceNames.TASK_COMPLETE = ["Task Complete"]`. **Không** nằm trong `byPythonName` (bảng đó được đối chiếu với Python) và **không** sửa `VoiceRules.RULES`: `voiceMatches` khớp theo tên chuẩn hoá `taskcomplete`, còn "Task" / "Mail" / "Commission" không khớp nhầm mục này.
- `IDLE_CYCLE` = Task → Mail → Commission → Task Complete; tàu thiếu mục nào thì bỏ qua sang mục kế (logic sẵn có). **Lưu ý**: vòng này dùng chung nên lớp nổi thường cũng nói thêm "Task Complete", không chỉ decor.
- `InteractionEngine.decor` (chỉ lúc chạy, không nằm trong `Settings`). Khi bật: `registerInteraction` chỉ đọc điểm đang lưu (giọng theo bậc thân mật dùng điểm thật) và trả về không Effect, không thông báo, không ghi; `onGiftClicked` và `onRingDropped` trả về rỗng (quà / nhẫn đã đủ điều kiện từ trước vẫn chờ ở màn chính; host coi `onRingDropped` rỗng là "từ chối" và đưa nhẫn về). Chạm, nhấn giữ và thoại khi rảnh vẫn nói và phát giọng bình thường. Tắt cờ thì mọi thứ về như cũ.

**Test mới**: `DecorModeTest` (:core, 11 ca): chạm 1–5 lần + nhấn giữ không đổi điểm / quà / nhẫn, không `Save`, không thông báo, vẫn có `Say` và `PlayAudio`; nhấn giữ vẫn phát Pledge; điểm = 999 không nhảy mốc quà trong decor, tắt cờ thì lên 1000 + có quà + thông báo; điểm = 149 không hiện nhẫn trong decor, tắt cờ thì hiện; nhẫn / quà đã có từ trước không nhận được trong decor, tắt cờ thì nhận được; giọng bậc thân mật dùng đúng điểm lưu (49 → Stranger trong decor, Friendly khi bình thường); vòng rảnh bốn mục, vẫn chạy trong decor và không ghi; bỏ qua mục thiếu (thiếu Mail, chỉ có Task Complete, không có mục nào → hẹn lại); `TASK_COMPLETE` khớp đúng mục của nó và không va với các bộ tên Python. Test cũ `idleVoicesRotateTaskMailCommission` giữ nguyên (bộ quote của nó không có "Task Complete" nên mục này bị bỏ qua, kết quả cũ không đổi).

**Đã kiểm chứng ở đâu**: người dùng chạy `:core:test` và xác nhận xanh (gồm 11 ca của `DecorModeTest`).

**Bạn kiểm**: `./gradlew :core:test` (kỳ vọng xanh toàn bộ, thêm 11 ca của `DecorModeTest`). Chưa có gì để thử trên thiết bị.

**Ghi chú cho bước 4 (nền)**: các ảnh trong `Background.zip` đều đục (không có alpha) và nhỏ hơn dự kiến: 11 ảnh 1024×576, 1 ảnh 1280×720, tổng 7,4 MB PNG. Phóng lên 1920×1080 chỉ làm to tệp mà không thêm nét; (Đã quyết lúc làm bước 4: giữ nguyên PNG và kích thước gốc, không đổi sang WebP.)

## Đợt sửa 13 (Màn hình decor — bước 3: cầu decor, màn hình, đồng hồ / pin / phụ đề / đổi trang phục / lối thoát) — người dùng xác nhận build + chạy ổn trên thiết bị

Làm theo cách nối đã chọn ở Đợt sửa 12. Nền hiện là gradient tạm (bước 4 thay bằng ảnh nền); lối vào hiện là một nút tạm ở Trang chủ (bước 5 thay bằng công tắc + ô Quick Settings + nút ở thông báo).

**`:overlay`**
- `DecorBridge.kt` (mới, công khai): `ui` (StateFlow: `active`, tên tàu, danh sách trang phục + chỉ số, ảnh nhân vật, phụ đề), `request(on)`, `tap()`, `longPress()`, `nextSkin()`, `selectSkin(i)`. Thứ tự không quan trọng: `request(true)` gọi trước khi dịch vụ chạy thì được nhớ và áp dụng khi controller đăng ký (`attach`); dịch vụ tắt (`detach`) thì `ui` về rỗng.
- `OverlayController` (cầu `DecorBridge.Host`): `decorSet(on)` bật `engine.decor`, ẩn nhân vật nổi + bong bóng + hiệu ứng bằng cờ RIÊNG `decorOn` (không đụng `visible`: thoát decor trả đúng trạng thái "ẩn / hiện" người dùng đã chọn; `applyCharacterVisibility` = `visible && !decorOn`). Khi `decorOn`: `say` / `showReply` / `showNotice` đưa chữ sang phụ đề của decor thay vì bong bóng (cùng thời gian hiện với bong bóng: `BubbleMath.displayMillis`; `hideBubble` / `hideBubbleAfter` cũng áp dụng cho phụ đề); `openChat` và `startCeremony` bị bỏ qua. `changeSkin` tách thành `changeSkin(delta)` + `applySkin(idx)` (dùng chung cho nút thông báo và màn decor). Ảnh / tên / danh sách trang phục được đẩy sang cầu mỗi khi nạp tàu hoặc đổi trang phục.

**`:app`**
- `DecorActivity`: toàn màn hình (ẩn thanh hệ thống, vuốt mép hiện tạm rồi tự ẩn lại), giữ sáng, khoá ngang `sensorLandscape`, tự xử lý đổi cấu hình (không dựng lại giữa chừng). Là CHỦ trạng thái "đang decor": mở thì `request(true)` (và bật dịch vụ nổi nếu chưa chạy), đóng thì `request(false)`. Thiếu quyền "Hiển thị trên ứng dụng khác": hiện màn hướng dẫn, cấp xong quay lại tự vào decor. Dịch vụ nổi tắt giữa chừng thì tự đóng.
- `DecorScreen.kt` (Compose): nhân vật ở giữa, vừa chiều cao khung (`DecorLogic.fitCharacter`, tối đa 90% bề rộng); đồng hồ lớn + ngày + pin góc dưới phải (giờ cập nhật đầu mỗi phút; 12 / 24 giờ theo hệ thống; ngày theo ngôn ngữ trong Cài đặt; pin đọc từ broadcast, cắm sạc thì màu xanh + ⚡); phụ đề góc dưới trái (dòng thông báo màu hồng phía trên, biểu tượng loa khi câu có giọng); nút đổi trang phục góc trên trái (chạm = bộ kế, giữ = danh sách chọn vẽ ngay trong màn này, không mở cửa sổ mới nên không làm hiện lại thanh hệ thống); chạm vùng trống = nút "Thoát" nhỏ ở góc trên phải, tự ẩn sau 4 giây (`DecorLogic.EXIT_BUTTON_MS`). Cỡ chữ / biểu tượng đều tính theo chiều cao khung thật, không dùng số cố định.
- Chạm nhân vật: ngưỡng nhấn giữ = `InteractionConstants.HOLD_MS` (1,5 s, như nhân vật nổi); vùng chạm là khung ảnh (như nhân vật nổi). Chạm nhiều lần do engine gộp như thường.
- `DecorLogic.kt`: phần thuần (đến đầu phút kế tiếp, % pin, vòng trang phục, khung nhân vật, định dạng giờ / ngày).
- Trang chủ: Mục "Màn hình decor" + nút "Mở màn hình decor" (tạm). Manifest: `DecorActivity` + chủ đề `Theme.MoeMoe.Decor` (nền đen, thanh hệ thống trong suốt, vẽ được dưới tai thỏ).

**Hành vi cần biết**
1. Thoát decor trả về trạng thái trước đó: nếu dịch vụ nổi do chính màn decor bật thì thoát decor sẽ tắt lại; nếu đang chạy sẵn thì giữ chạy và nhân vật nổi hiện lại.
2. Rời màn hình khi máy đang sáng (Home, đa nhiệm, ứng dụng khác) thì decor tự kết thúc để nhân vật nổi quay lại; tắt màn hình bằng nút nguồn thì giữ nguyên (bật lại vẫn là decor).
3. Trong decor, lệnh "Chat" từ thông báo bị bỏ qua; thông báo của engine (đổi trang phục, lỗi mạng...) hiện ở dòng hồng của phụ đề.
4. Ảnh nhân vật lấy từ cache sẵn có (cao tối đa 240 dp × 3 × mật độ màn hình, tức 720 dp): đủ nét tới khung cao ~720 dp; máy tính bảng rất lớn có thể bị phóng nhẹ.

**Test mới**: `DecorBridgeTest` (:overlay, 8 ca: yêu cầu trước khi dịch vụ sẵn sàng, không vào decor khi chưa yêu cầu, định tuyến thao tác, bỏ qua lệnh khi chưa có controller, `detach` xoá giao diện nhưng nhớ yêu cầu, controller cũ đóng muộn không xoá của controller mới, `publish` giữ các trường khác); `DecorLogicTest` (:app, 8 ca: đầu phút, % pin, vòng trang phục, khung nhân vật, giờ 24 / 12, ngày theo múi giờ).

**Chưa chạy**: không biên dịch được trong sandbox; toàn bộ mã `:overlay` / `:app` mới chỉ được đọc tĩnh (Compose chưa dựng thử). Có thể còn lỗi biên dịch nhỏ: gửi log mình sửa.

**Sửa sau lần chạy test đầu**: `DecorScreen.kt:160` lỗi biên dịch `'val maxHeight: Dp' cannot be called in this context with an implicit receiver` — `maxHeight` của `BoxWithConstraintsScope` bị `@LayoutScopeMarker` chặn khi dùng ngầm từ trong `Box { }` lồng bên trong. Đổi thành `(hDp * 0.8f).dp` (cùng cách tính với nền tối ở dòng 117). Các chỗ khác trong `app/` không dùng `maxWidth` / `maxHeight` / `minHeight` ngầm. Lỗi `Could not connect to Kotlin compile daemon` ở đầu log chỉ là cảnh báo (Gradle tự chuyển sang biên dịch không qua daemon).

**Chỉnh giao diện sau lần chạy thật (bước 3)**:
- Nút đổi trang phục: chỉ còn biểu tượng (nút tròn), không hiện tên bộ; nút thoát: dấu X (`ic_decor_close.xml`) thay cho chữ "Thoát".
- Phụ đề: bỏ nền đen mờ, chỉ còn chữ có đổ bóng; cỡ chữ = 1/3 cỡ cũ (`DecorLogic.subtitleTextSp`, tối thiểu 10 sp để khung thấp vẫn đọc được; muốn nhỏ hơn nữa đổi `SUBTITLE_MIN_SP`); biểu tượng loa và chữ báo mốc thu nhỏ theo; hộp phụ đề hẹp lại còn 40% bề ngang để không đụng đồng hồ.
- Font: dùng **Be Vietnam Pro** (SemiBold + Bold, `res/font/`, giấy phép SIL OFL 1.1, kèm `assets/licenses/BeVietnamPro-OFL.txt`) cho mọi chữ trên màn decor, thay cho font hệ thống nét mỏng (giờ trước đây dùng Light). Có đủ dấu tiếng Việt. Thêm khoảng 270 KB vào APK.
- Đồng hồ: căn lề phải; giờ ở trên, hàng dưới có pin (trái) và ngày (phải) với hai đầu thẳng mép khối. Pin nhỏ lại, biểu tượng và số % cùng hàng, cao bằng chữ số. Font không có ký tự ⚡ nên tia sét khi đang sạc được vẽ tay trên biểu tượng pin.
- Nền ảnh: làm ở bước 4 (Đợt sửa 14).
- Việc cần kiểm tay thêm: chữ phụ đề còn rõ trên nền sáng không (khi có ảnh nền ở bước 4), hàng pin/ngày thẳng mép với giờ ở điện thoại và máy tính bảng, tia sét hiện khi cắm sạc.

**Bạn kiểm**
1. `./gradlew :core:test :overlay:testDebugUnitTest :app:testDebugUnitTest --continue`, rồi build APK.
2. Trên máy thật, Trang chủ → "Mở màn hình decor" (bật nhân vật trước hay chưa đều được):
   - Nằm ngang, giữ sáng, ẩn thanh hệ thống (vuốt từ mép: hiện tạm rồi ẩn lại); nhân vật nổi biến mất.
   - Chạm nhân vật: có lời thoại + giọng, phụ đề góc dưới trái kèm biểu tượng loa; chạm 2 / 3 / 4 / 5 lần và giữ 1,5 giây phát đúng loại thoại. Thoát rồi xem tab Nhân vật: điểm không đổi, không có quà / nhẫn mới.
   - Đồng hồ / ngày / pin góc dưới phải (thử cắm sạc; thử đổi định dạng 12 / 24 giờ của hệ thống).
   - Nút góc trên trái: chạm = bộ kế (có dòng hồng "đổi trang phục"), giữ = danh sách; thoát rồi vào lại: nhớ bộ cuối.
   - Chạm vùng trống: nút "Thoát" hiện rồi tự ẩn; Back đóng decor (đang mở danh sách thì Back đóng danh sách trước).
   - Home / đa nhiệm: decor đóng, nhân vật nổi trở lại (nếu trước đó đang bật). Nút nguồn: tắt rồi bật màn hình vẫn là decor.
   - Chưa cấp quyền "Hiển thị trên ứng dụng khác": hiện màn hướng dẫn; cấp xong quay lại thì vào decor.
   - Đang decor, bấm "Thoát" ở thông báo của nhân vật: decor tự đóng.
   - Máy tính bảng, chế độ chia đôi màn hình, máy có tai thỏ.

## Đợt sửa 14 (Màn hình decor — bước 4: hình nền) — người dùng xác nhận build + chạy ổn trên thiết bị

**Nguồn nền** (theo thứ tự ưu tiên): ảnh người dùng chọn → ảnh có sẵn trong app → ảnh mặc định. Chọn "ảnh của bạn" mà không còn ảnh (nhập cài đặt sang máy khác, xoá dữ liệu) hoặc chọn một ảnh có sẵn đã không còn trong app thì tự về mặc định.

**Khoá cài đặt mới** (chỉ có ở Android; nằm trong bộ lọc `androidOnlyKeys` của `SettingsTest`): `decor_background` = `"default"` (mặc định) | `"user"` | `"asset:<tên tệp>"`. Giá trị lạ / sai kiểu / tên tệp có dấu gạch chéo hay quá 80 ký tự -> `"default"`; `user` và tiền tố `asset:` không phân biệt hoa thường (tên tệp giữ nguyên). Có trong file xuất / nhập JSON; **ảnh người dùng chọn thì KHÔNG nằm trong file xuất**, nhập sang máy thiếu ảnh thì lúc nạp tự về mặc định.

**`:core`** — `DecorBackgrounds.kt` (thuần): `normalize`, `resolve(choice, ảnhCóSẵn, đãCóẢnhNgườiDùng)` -> `Source` (`Default` / `User` / `Asset(tên)`), `choiceOf`, `sortedAssets` (mặc định đứng đầu, còn lại theo số trong tên), `numberOf` (nhãn "Nền 101").

**`:data`** — `DecorBackgroundStore.kt`: chép ảnh người dùng vào `filesDir/decor/user_background.img` qua tệp tạm + đổi tên nguyên tử; từ chối ảnh quá 40 MB, tệp rỗng hoặc không đọc được (giữ nguyên ảnh cũ, không để lại tệp tạm); `stamp()` đổi mỗi khi ảnh đổi.

**`:app`**
- `assets/decor_bg/`: 12 ảnh PNG của `Background.zip`, giữ nguyên PNG và kích thước gốc (11 ảnh 1024×576, 1 ảnh 1280×720; tổng khoảng 7,4 MB, APK nặng thêm chừng đó). Đổi tên cho gọn: `Skin_BG_111-Default.png` -> `default.png`, còn lại `bg_<số>.png` (101, 126, 142, 152, 155, 320, 508, 510, 536, 551, 552). Ảnh gốc từ Azur Lane Wiki (mục Skin Backgrounds), dùng cá nhân.
- `DecorImages.kt`: giải mã bằng `ImageDecoder` (tự xoay theo EXIF, thu nhỏ ngay lúc giải mã: cạnh dài tối đa 2560 px cho nền, 360 px cho ảnh xem trước) nên ảnh chụp lớn không làm tràn bộ nhớ; nguồn đã chọn hỏng thì lùi về ảnh mặc định.
- `DecorScreen`: nền phủ toàn màn hình, cắt và phóng to cho vừa (`ContentScale.Crop`), hiện dần trong 0,4 giây; lớp tối nhẹ ở đáy cho chữ đồng hồ giữ nguyên. Trong lúc nạp (hoặc nếu ảnh nào cũng hỏng) vẫn là nền gradient tối. `DecorActivity` đợi cài đặt đọc xong mới nạp nền, để khỏi chớp ảnh mặc định rồi mới đổi sang ảnh đã chọn.
- `DecorBackgroundUi.kt` + Trang chủ: mục **"Hình nền decor"** dưới mục "Màn hình decor": hàng ảnh nhỏ để chọn (ảnh của bạn nếu đã có, rồi ảnh có sẵn; ô đang chọn có viền đậm), nút **"Chọn ảnh từ thư viện"** (trình chọn ảnh của hệ thống `PickVisualMedia`, không cần quyền bộ nhớ), **"Khôi phục mặc định"** (chỉ đổi lựa chọn, giữ ảnh của bạn trong danh sách) và **"Tải thêm hình nền"** (mở trang trong `link tải BG.txt`).
- Mục "skin background" trên Wiki: trong mã Android không có mục nào hiện cho người dùng để bỏ. Chỉ có bộ lọc trong `WikiParsers.kt` loại ảnh BG khỏi danh sách trang phục; giữ nguyên (bỏ đi thì ảnh nền lại lọt vào danh sách trang phục).

**Test mới**: `DecorBackgroundsTest` (:core, 6 ca: chuẩn hoá, chọn nguồn và lùi về mặc định, `choiceOf` ngược của `resolve`, sắp xếp danh sách, nhãn số, khoá cài đặt `sanitize`), `DecorBackgroundStoreTest` (:data, 7 ca: lưu, thay ảnh, quá lớn, ảnh hỏng, đọc lỗi giữa chừng, xoá, `validate` thấy bản chép đầy đủ), thêm 1 ca vào `SettingsBackupTest` (xuất / nhập, bản cũ không có khoá, giá trị bẩn); `SettingsTest` thêm khoá vào `androidOnlyKeys`.

**Đã chạy thử trong sandbox** (kotlinc, không có Gradle): toàn bộ logic của `DecorBackgrounds` và 7 ca của `DecorBackgroundStore` (với `kotlin.test` thay bằng bản tối giản). **Chưa chạy**: Gradle, `Settings.sanitize` (cần kotlinx.serialization), `SettingsBackupTest`, và toàn bộ phần Compose / `ImageDecoder` / trình chọn ảnh.

**Sau lần chạy test đầu của bước 4**:
- `NoSuchMethodError: Settings.<init>` / `Settings.copy$default` (ở `OverlayLogicTest` và `SettingsBackupTest`) **không phải lỗi mã**: lớp đã biên dịch trong `:overlay` / `:data` còn là bản cũ, gọi `Settings` theo chữ ký chưa có khoá `decor_background` (Gradle không biên dịch lại các nơi gọi sau khi `Settings` thêm một trường). Cách xử lý: `./gradlew clean` rồi chạy lại lệnh test. Mỗi lần `Settings` thêm trường mà gặp lỗi này thì làm tương tự.
- `DecorLogicTest` (`characterFitsTheScreenHeight`, `aVeryWideCharacterIsCappedByWidth`) ghi cứng 1.0 và 0.9; khi chỉnh `CHARACTER_HEIGHT_FRACTION` / `CHARACTER_MAX_WIDTH_FRACTION` trong `DecorLogic.kt` (log cho thấy máy bạn đang dùng 0.8 và 0.7) thì test hỏng. Hai test này nay tính kỳ vọng từ chính các hằng số, nên chỉnh cỡ nhân vật thoải mái; đã chạy thử trong sandbox với cả hai bộ giá trị.

**Bạn kiểm**
1. `./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest --continue`, rồi build APK.
2. Trang chủ → "Hình nền decor": thấy 12 ảnh nhỏ (Mặc định đứng đầu, ô đang chọn có viền); chạm một ảnh rồi "Mở màn hình decor": nền đổi đúng, phủ kín, không méo.
3. "Chọn ảnh từ thư viện": chọn ảnh chụp (thử cả ảnh chụp dọc): decor dùng ảnh đó, không méo / không bị xoay lệch; ô "Ảnh của bạn" xuất hiện đầu hàng và đang được chọn. Chọn ảnh khác: ảnh cũ bị thay. Thử chọn tệp không phải ảnh (nếu trình chọn cho phép): hiện lỗi đỏ, ảnh cũ còn nguyên.
4. "Khôi phục mặc định": decor về ảnh mặc định, ô "Ảnh của bạn" vẫn còn để chọn lại; nút này mờ đi khi đang ở mặc định.
5. Xuất JSON (tab Công cụ) rồi nhập lại: lựa chọn nền còn; xoá dữ liệu app rồi nhập file đó (chọn "ảnh của bạn"): decor tự về ảnh mặc định, không lỗi.
6. "Tải thêm hình nền": mở trình duyệt đến trang Skin Backgrounds.
7. Chữ phụ đề, đồng hồ, pin còn đọc rõ trên cả nền sáng nhất (ví dụ `bg_551`, `bg_536`); nếu có ảnh nào khó đọc, báo mình số ảnh để thêm lớp tối.

## Đợt sửa 15 (Màn hình decor — nhân vật lơ lửng, thu nhỏ chữ ngày) — người dùng xác nhận chạy ổn

- **Nhân vật lơ lửng**: `DecorFloating.kt` — `Modifier.decorHover()` nhích nhân vật lên xuống nhẹ và êm (chậm ở hai đầu, `FastOutSlowInEasing`, `RepeatMode.Reverse`), lặp mãi. Biên độ = 2% chiều cao nhân vật mỗi bên (`AMPLITUDE_FRACTION`), nửa chu kỳ 2,2 giây (`HALF_PERIOD_MS`, cả chu kỳ 4,4 giây); muốn bay mạnh / yếu / nhanh / chậm hơn thì đổi hai hằng số này. Vị trí chỉ đọc lúc vẽ (`graphicsLayer`) nên không làm vẽ lại cả màn hình mỗi khung hình; tự dừng nếu người dùng tắt hiệu ứng động của hệ thống. Đặt trước `pointerInput` nên vùng chạm đi theo nhân vật. Không có công tắc tắt trong Cài đặt (nếu cần thì thêm một khoá Android-only như `decor_background`).
- **Chữ ngày tháng**: cỡ = 2/3 cỡ cũ (`DATE_TEXT_FRACTION = 0.05 × 2/3` × chiều cao khung, trong `DecorScreen.kt`).
- Test mới: `DecorFloatingTest` (2 ca, kỳ vọng tính từ hằng số). Phần chuyển động là Compose nên kiểm tay.
- **Bạn kiểm**: mở decor, nhân vật nhích lên xuống êm, không giật, không bị cắt đầu / chân ở mép màn hình; chạm và nhấn giữ nhân vật vẫn ra đúng lời thoại (kể cả lúc nhân vật đang nhích); ngày tháng nhỏ hơn và còn thẳng hàng với pin; thử bật "Xoá hiệu ứng động" trong Tuỳ chọn nhà phát triển / Trợ năng: nhân vật đứng yên, không lỗi.

## Đợt sửa 16 (lời thoại ở lại tới khi hết giọng; nút Chat ở thông báo) — người dùng báo toàn bộ đợt sửa của bước 4 hoạt động; nút Chat ở thông báo sẽ được THAY bằng nút Decor ở bước 5

**1. Chữ lời thoại chỉ tắt sau khi giọng phát hết (toàn ứng dụng: bong bóng nổi và phụ đề decor)**
- Câu thoại CÓ giọng (có file giọng, âm lượng > 0, đã nạp tàu): `OverlayController.say` giữ chữ (`persist`) ngay từ lúc hiện; khi `VoicePlayer` báo giọng đã bắt đầu phát ([onVoiceReport]) mới hẹn giờ tắt = độ dài giọng + 0,3 s + 1 s đuôi (cùng hằng số với lễ trao nhẫn: `TAIL_S`, `HOLD_TAIL_MS`). Tính trong `BubbleMath.voiceBubbleRemainingMs` (có test).
- Chữ không bao giờ tắt SỚM hơn trước đây: thời gian đọc thường lệ (3,5–12 s theo độ dài chữ, tính từ lúc chữ hiện, kể cả thời gian chờ tải giọng) vẫn là mức tối thiểu; giọng ngắn mà chữ dài thì chữ vẫn ở đủ thời gian đọc.
- Giọng không phát được (mất mạng, file hỏng): về đúng hành vi cũ (tắt theo thời gian đọc). Chốt chặn 30 s (`BubbleMath.VOICE_GUARD_MS`) phòng giọng không báo về.
- Không đổi: hồi đáp của Chatbot (đi qua `showReply`, vẫn theo `displaySeconds`), thông báo không có giọng, lễ trao nhẫn (engine đã tự giữ bong bóng + hiệu ứng, host để nguyên).
- Làm ở lớp host (`OverlayController`) chứ không đổi engine, nên không đụng test engine (`:core`). Test mới: `VoiceBubbleHoldTest` (:overlay, 6 ca). Phần nối với bong bóng / phụ đề là Android nên kiểm tay.

**2. Nút "Chat" ở thông báo không hoạt động**
- Trong app chỉ có MỘT ô Quick Settings (Hover); nút Chat nằm ở thông báo của nhân vật nổi.
- Nguyên nhân tìm được: `openChat` lặng lẽ bỏ qua khi Chatbot đang tắt (mặc định TẮT) hoặc Hover Mode đang bật (và trong decor), nên nút trông như hỏng. Nút ⋯ trên nhân vật thì khác: Chatbot tắt -> mở app.
- Nay (`OverlayController.openChatFromAction`): Chatbot bật -> mở ô nhập; Chatbot tắt -> Toast "Chatbot đang tắt. Bật Chế độ Chatbot trong Cài đặt..." và thử mở app ở Cài đặt (từ thông báo Android có thể chặn mở màn hình, nên đã có Toast); Hover bật -> Toast "Đang ở Hover Mode: tắt Hover để chat."; trong decor vẫn bỏ qua (như mục 3 của Đợt sửa 12).
- `ChatInputOverlay`: khi cửa sổ nhập nhận focus thì xin hiện bàn phím lần nữa (mở từ thông báo, lúc đầu bảng thông báo còn giữ focus nên lệnh hiện bàn phím có thể bị bỏ qua).
- Chưa kiểm chứng trên thiết bị: nếu sau bản này nút vẫn không làm gì khi Chatbot ĐÃ bật và Hover tắt thì nguyên nhân là chỗ khác (gửi logcat thẻ `MoeOverlay` hoặc nhật ký lỗi trong tab Công cụ).

**Bạn kiểm**
1. `./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest --continue`.
2. Chạm nhân vật nhiều lần / nhấn giữ / chờ thoại rảnh: chữ ở lại tới khi giọng hết rồi mới tắt, không biến mất giữa chừng; câu giọng ngắn chữ dài thì chữ vẫn ở đủ lâu. Làm cả trong decor (phụ đề).
3. Tắt âm lượng giọng (hoặc tàu chưa tải giọng / tắt mạng): chữ tắt theo thời gian đọc như trước.
4. Chatbot: gửi tin, câu trả lời hiện và tắt như cũ.
5. Nút Chat ở thông báo, lần lượt: Chatbot tắt (thấy Toast, app mở Cài đặt); Chatbot bật (ô nhập hiện, bàn phím hiện); Hover bật (thấy Toast).

## Đợt sửa 17 (Giao diện: sửa bố cục ô chọn chế độ sáng / tối) — chưa chạy trên thiết bị

- **Lỗi người dùng báo**: màn ngang thì một ô cao hơn hai ô kia; điện thoại dọc thì ô bị vỡ, chữ bị bẻ thành cột.
- **Nguyên nhân**: ô đang chọn là `MoeButton` (hộp tự vẽ), hai ô còn lại là `OutlinedButton`: hai loại nút khác nhau, cả ba không chia đều bề ngang. Màn hẹp thì ô cuối bị ép còn vài chục dp nên chữ bẻ từng ký tự; chữ "Theo hệ thống" dài cũng dễ xuống dòng làm ô cao lên. (Mình chưa xác định chính xác vì sao ô cao hơn ở màn ngang; cách mới ép cả ba ô cùng một chiều cao cố định nên không còn phụ thuộc điều đó.)
- **Sửa**: `MoeSegmented.kt` (mới): các ô chia đều bề ngang (`weight(1f)`), cao cố định 40 dp, chữ một dòng (dài quá thì cắt bằng "…"). Ô đang chọn nền gradient như `MoeButton`, ô còn lại chỉ có viền. Trang chủ dùng nó cho mục "Giao diện". Nhãn tiếng Việt "Theo hệ thống" rút thành "Hệ thống" (tiếng Anh vẫn "System").
- Mục "Ngôn ngữ" (hai nút Tiếng Việt / English) giữ nguyên; nếu cũng bị vỡ ở màn hẹp thì dùng `MoeSegmented` cho nó.
- **Bạn kiểm**: Trang chủ → "Giao diện": cả ba ô cùng cao và đều nhau ở điện thoại dọc, điện thoại ngang, máy tính bảng; chọn Sáng / Tối / Hệ thống đổi giao diện đúng; thử cỡ chữ hệ thống lớn nhất: chữ bị cắt "…" chứ ô không cao lên.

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
| Chữ Nhật của lời thoại: nhận diện theo chữ viết, nhóm ngôn ngữ, ghép `text_ja` (Android-only, không có vector Python) | `QuoteLanguages.kt` |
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
| Phân tích HTML Wiki (Jsoup, đối chiếu vector Python; thêm `parseQuoteGroups` lấy mọi nhóm ngôn ngữ của trang Quotes) | `WikiParsers.kt` |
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
| Chữ vi / en cho mọi thông báo, lỗi chat và trạng thái dịch lời thoại; lệnh dịch từ :app | `OverlayStrings.kt`, `TranslateRequest.kt` |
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
Chế độ decor (màn hình chờ trang trí): host đặt `engine.decor = true` thì chạm / nhấn giữ vẫn nói và phát giọng nhưng không cộng điểm, không sinh quà / nhẫn, không ghi (xem Đợt sửa 12); đặt lại `false` để về như cũ.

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
