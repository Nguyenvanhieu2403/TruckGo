# TruckGo

Nền tảng kết nối khách hàng thuê xe tải với tài xế.

- Sprint 1: nền tảng kỹ thuật (Angular SPA, Spring Boot, PostgreSQL, Redis, Flyway).
- Sprint 2: tài khoản, xác thực/phân quyền, hồ sơ người dùng, hồ sơ tài xế, phương tiện, duyệt của quản trị viên.
- Sprint 3: **quản lý đơn vận chuyển** — wizard 5 bước, nhiều điểm giao, nhiều dòng hàng, tổng trọng lượng/thể tích do máy chủ tính, yêu cầu xe, dịch vụ bổ sung, ảnh hàng hóa trên MinIO, lưu nháp/đăng/sửa/hủy/xóa nháp, lịch sử trạng thái.
- Sprint 4: **Pricing Engine** — bảng giá theo loại xe do ADMIN quản lý, tính giá theo quãng đường thực tế, khối lượng, thể tích, dịch vụ, điểm dừng, khung giờ và phụ phí khác; báo giá có phiên bản và snapshot, khách xác nhận/từ chối, ADMIN xử lý báo giá thủ công.

- Sprint 5: **Marketplace tài xế** — tìm/nhận đơn, đơn nhiều xe, chống trùng lịch, gỡ/thay tài xế, thông báo realtime.
- Sprint 6: **thực hiện chuyến và GPS** — vòng đời chuyến, theo dõi vị trí, ảnh mốc, OTP nhận hàng, sự cố.
- Hoàn thiện (nhánh `main`): **đánh giá tài xế**, job dọn phiên đăng nhập hết hạn, giao diện admin đổi trạng thái người dùng.
- Sprint 7: **thanh toán, hoa hồng, ví tài xế, rút tiền, đối soát** và **chat theo đơn**.
- Sprint 8 (nhánh `sprint-8`): **hoàn thiện bản web** — lưu trữ S3 cấu hình được; xác minh email/SĐT, quên mật khẩu, quản lý thiết bị; adapter email/SMS; giấy tờ tài xế/xe và ảnh đại diện; bỏ qua điểm dừng, giao thất bại, hoàn hàng, hủy/đổi tài xế khi đang chạy; khiếu nại và hoàn tiền; chat realtime có ảnh; tài xế đánh giá khách, kiểm duyệt đánh giá; màn hình dịch vụ theo điểm dừng; ETA cơ bản; thanh toán VNPay (sandbox).

Chưa có: hóa đơn điện tử, MoMo/ZaloPay, ứng dụng di động native (GPS nền, push).

## Kiến trúc

- `frontend/`: Angular 22 standalone, TypeScript strict, Router, Reactive Forms, HttpClient, Signals; functional interceptor/guard. Không dùng UI library — dùng SCSS tự viết như Sprint 1 (UI kit chung trong `src/styles.scss`).
- `backend/`: Java 21, Spring Boot 3.5, Spring Security 6 (OAuth2 Resource Server + Nimbus JOSE cho JWT), JPA, Redis, Validation, Flyway; REST prefix `/api/v1`.
- PostgreSQL là nguồn dữ liệu chính (tài khoản, hồ sơ, xe, phiên refresh, audit log). Hibernate `validate`, schema do Flyway quản lý.
- Redis dùng cho giới hạn số lần đăng nhập và cache danh mục đặt đơn (không bao giờ cache đơn hàng).
- MinIO (S3) lưu ảnh hàng hóa trong bucket riêng tư; PostgreSQL chỉ lưu metadata.
- Nginx phục vụ SPA và proxy `/api` về backend **cùng origin**, nên cookie refresh `SameSite=Strict` hoạt động không cần CORS.

Package backend (package-by-feature): `auth`, `security`, `user`, `driver`, `vehicle`, `admin`, `catalog` (danh mục + cache), `shipment` (đơn vận chuyển), `storage` (`StorageService` + adapter MinIO), `geo` (abstraction bản đồ), `pricing` (`engine` tính giá thuần, `route` quãng đường, `config` bảng giá, `quote` báo giá), `common`.

## Kiến trúc xác thực

```
Đăng nhập ──► access token (JWT HS256, 15 phút) trong JSON body ──► Angular giữ trong bộ nhớ
          └─► refresh token (ngẫu nhiên 256-bit, 7 ngày) trong cookie HttpOnly, Path=/api/v1/auth
                 DB chỉ lưu SHA-256 của token (bảng auth_sessions)
```

- **Access token** — claims: `sub` (user UUID), `roles`, `sid` (session family), `iat`, `exp`, `iss`, `jti`. Không chứa email/phone/mật khẩu. Backend kiểm tra chữ ký, `iss`, `exp`; sau đó **đọc lại role và trạng thái tài khoản từ DB ở mỗi request** — khóa tài khoản có hiệu lực ngay, không chờ token hết hạn.
- **Refresh token rotation** — mỗi lần `/auth/refresh` thành công: token cũ bị đánh dấu `ROTATED` (lưu `replaced_by_session_id`), cấp token mới cùng *family*. Dòng session bị khóa `SELECT … FOR UPDATE` nên các request đồng thời với cùng token được tuần tự hóa: đúng một request thắng.
- **Phát hiện tái sử dụng** — dùng lại token đã `ROTATED`:
  - trong khoảng ân hạn `REFRESH_REUSE_GRACE` (mặc định 10 giây — trường hợp hai tab refresh cùng lúc): trả 401, không làm gì thêm; frontend thử lại một lần sau 300ms với cookie mới;
  - sau khoảng ân hạn: coi là token bị đánh cắp → thu hồi **toàn bộ family** (`REUSE_DETECTED`), log cảnh báo.
- **Logout** — thu hồi family của refresh token hiện tại và xóa cookie. **Access token đã cấp vẫn hợp lệ tới khi hết hạn (tối đa 15 phút)** vì hệ thống không dùng denylist cho access token. Frontend bỏ access token khỏi bộ nhớ ngay. Riêng tài khoản bị khóa/tạm ngưng thì access token bị từ chối ngay nhờ kiểm tra trạng thái theo từng request.
- **Đổi mật khẩu** — thu hồi mọi phiên khác (`PASSWORD_CHANGED`), giữ phiên hiện tại (nhận diện qua claim `sid`).
- **Admin khóa/tạm ngưng tài khoản** — thu hồi mọi phiên (`ACCOUNT_DISABLED`).

### CSRF và CORS

- API nghiệp vụ chỉ nhận `Authorization: Bearer`, trình duyệt không tự gửi header này → không có bề mặt CSRF; CSRF của Spring được tắt có chủ đích.
- Hai endpoint dùng cookie (`/auth/refresh`, `/auth/logout`) được bảo vệ bằng: cookie `SameSite=Strict` + path-scoped; **bắt buộc header `X-Requested-With`** (form cross-site không gửi được, script cross-origin phải qua preflight CORS); header `Origin` nếu có phải cùng origin hoặc nằm trong `CORS_ALLOWED_ORIGINS`.
- CORS chỉ cho phép origin cấu hình rõ ràng (cấm `*`), `allowCredentials=true`, header cho phép: `Authorization, Content-Type, X-Request-ID, X-Requested-With`.

### Chống dò mật khẩu

- Redis đếm (Lua `INCR`+`PEXPIRE`, atomic) theo cửa sổ cố định: **5 lần sai / identifier / 15 phút** và **30 lần thử / IP / 15 phút** → `429` + `Retry-After`. Khóa Redis dùng hash của identifier, không lưu email/phone.
- **Redis không khả dụng → fail-open** (cho phép đăng nhập, log cảnh báo): lỗi hạ tầng không khóa người dùng; BCrypt vẫn giới hạn tốc độ thử.
- Sai mật khẩu và tài khoản không tồn tại trả **cùng thông báo 401**; khi không tìm thấy tài khoản vẫn chạy BCrypt với hash giả để thời gian phản hồi tương đương. Trạng thái khóa (403) chỉ tiết lộ sau khi mật khẩu đúng.

## Vai trò và phân quyền

| Nhóm API | Quyền |
|---|---|
| `POST /auth/register/*`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `GET /health`, `/actuator/health`, `/actuator/info` | Công khai |
| `/users/me/**` | Mọi người dùng đã xác thực (chỉ dữ liệu của chính mình) |
| `/drivers/me/**`, `/vehicles/**` | `DRIVER` + kiểm tra quyền sở hữu |
| `/admin/**` | `ADMIN` |

- Kiểm tra hai lớp: rule URL trong `SecurityFilterChain` và `@PreAuthorize` trên controller.
- Danh tính luôn lấy từ principal đã xác thực; request không có trường `userId`/`driverId`/`role`/`status`/`verificationStatus` (Jackson bỏ qua nếu client gửi).
- Truy cập xe của tài xế khác trả **404** (không tiết lộ UUID có tồn tại).
- `401` khi chưa xác thực/token sai/hết hạn, `403` khi thiếu quyền; luôn theo envelope chuẩn.
- Route guard ở Angular chỉ phục vụ UX; mọi quyền được backend kiểm tra độc lập.

## Danh sách API (`/api/v1`)

| Method | Path | Mô tả |
|---|---|---|
| POST | `/auth/register/customer` | Đăng ký khách hàng (201) |
| POST | `/auth/register/driver` | Đăng ký tài xế + tạo hồ sơ `NOT_SUBMITTED` trong cùng transaction |
| POST | `/auth/login` | `{identifier, password}` — email hoặc SĐT |
| POST | `/auth/refresh` | Cookie + `X-Requested-With`; xoay vòng refresh token |
| POST | `/auth/logout` | Thu hồi phiên, xóa cookie |
| GET / PATCH | `/users/me` | Xem / cập nhật họ tên, email, SĐT |
| POST | `/users/me/change-password` | Đổi mật khẩu |
| GET / PATCH | `/drivers/me` | Xem / sửa số và hạng GPLX |
| POST | `/drivers/me/submit-verification` | Gửi hồ sơ duyệt |
| POST | `/vehicles` | Đăng ký xe |
| GET | `/vehicles/my` | Xe của tôi |
| GET / PATCH | `/vehicles/{id}` | Chi tiết / cập nhật một phần |
| POST | `/vehicles/{id}/submit-verification` | Gửi xe duyệt |
| GET | `/admin/drivers/pending?page=&size=` | Hồ sơ chờ duyệt (phân trang, cũ nhất trước, size ≤ 100) |
| POST | `/admin/drivers/{id}/approve` · `/reject` | Duyệt / từ chối (`{reason}` 5–500 ký tự) |
| GET | `/admin/vehicles/pending?page=&size=` | Xe chờ duyệt |
| POST | `/admin/vehicles/{id}/approve` · `/reject` | Duyệt / từ chối |
| GET | `/admin/users?role=&status=&page=` | Danh sách người dùng |
| POST | `/admin/users/{id}/status` | `{status, reason}` — ACTIVE/SUSPENDED/LOCKED (không áp dụng cho chính mình hay ADMIN khác) |

Lỗi validation/nghiệp vụ theo trường trả `data: { "field": "thông báo" }` (400/409). Swagger UI (`/swagger-ui.html`) có scheme `bearerAuth`, chỉ bật ở profile dev.

### Quy tắc nghiệp vụ chính

- **Liên hệ**: cần ít nhất email hoặc SĐT. Email chuẩn hóa chữ thường; SĐT di động Việt Nam chuẩn hóa về E.164 (`0912 345 678` → `+84912345678`).
- **Mật khẩu**: 8–72 byte (giới hạn của BCrypt), có chữ và số; hash BCrypt (strength 10, cấu hình `BCRYPT_STRENGTH`).
- **Trạng thái tài khoản**: `ACTIVE`, `SUSPENDED`, `LOCKED`, `PENDING_VERIFICATION`. Chỉ `ACTIVE` được đăng nhập và gọi API. *Quyết định*: chưa có kênh OTP/email nên tài khoản mới là `ACTIVE` với `email_verified=false`, `phone_verified=false`; `PENDING_VERIFICATION` được dành cho luồng xác minh ở sprint sau (đổi `AuthService.INITIAL_STATUS`). Đổi email/SĐT luôn đặt lại cờ xác minh về `false`.
- **GPLX**: số 12 chữ số (`DRIVER_LICENSE_NUMBER_PATTERN`), hạng thuộc `B,B2,C1,C,CE,D,FC` (`DRIVER_ALLOWED_LICENSE_CLASSES`), unique.
- **Hồ sơ tài xế / xe**: `NOT_SUBMITTED → PENDING_REVIEW → APPROVED | REJECTED`. Không tự duyệt khi đăng ký. Đang chờ duyệt thì không sửa được (409). Sửa thông tin quan trọng của hồ sơ/xe đã duyệt → tự quay về `PENDING_REVIEW`. Admin chỉ quyết định được mục đang `PENDING_REVIEW`; lưu `reviewed_by`, `reviewed_at`, lý do; ghi audit trong cùng transaction.
- **Xe**: biển số chuẩn hóa (`51C-123.45` → `51C12345`), unique; tải trọng 1–60.000 kg, kích thước > 0 (dài ≤ 2000, rộng ≤ 400, cao ≤ 500 cm); hạn đăng kiểm phải sau hôm nay (khi tạo, sửa và gửi duyệt); `vehicle_type` là enum (`VAN, SMALL_TRUCK, MEDIUM_TRUCK, LARGE_TRUCK, CONTAINER_TRUCK, REFRIGERATED_TRUCK`). Một tài xế có nhiều xe.
- Chỉ tài xế `APPROVED` có xe `APPROVED` mới đủ điều kiện nhận đơn (áp dụng khi Sprint 3 xây nghiệp vụ đơn).

## Quản lý đơn vận chuyển (Sprint 3)

### Quy trình tạo đơn (`/customer/shipments/create`)

| Bước | Nội dung |
|---|---|
| 1. Địa điểm | Thời gian lấy hàng, hạn giao (tuỳ chọn); điểm lấy và một hoặc nhiều điểm giao: người liên hệ, SĐT, tỉnh/quận/phường, địa chỉ chi tiết, GPS tuỳ chọn, ghi chú |
| 2. Hàng hóa | Nhiều dòng hàng: tên, loại, mô tả, số kiện, kg/kiện, dài × rộng × cao; tổng tạm tính; ảnh hàng hóa (sau khi lưu nháp) |
| 3. Phương tiện | Loại xe theo tải trọng danh nghĩa (hoặc để hệ thống gợi ý), loại thùng, số xe, tải trọng/kích thước thùng tối thiểu; cảnh báo nếu hàng nặng hơn tải trọng |
| 4. Dịch vụ | Bốc/dỡ hàng, điều kiện địa điểm, đặc điểm hàng, yêu cầu khác, ghi chú — sinh tự động từ danh mục |
| 5. Xác nhận | Tổng hợp toàn bộ; giá cước hiển thị *“Chưa tính giá – sẽ được hệ thống báo giá ở bước tiếp theo”*; **Lưu nháp** hoặc **Đăng đơn** |

Wizard kiểm tra từng bước trước khi đi tiếp, giữ dữ liệu khi quay lại, chặn bấm lặp, ánh xạ lỗi từ máy chủ về đúng trường và bước, hỏi xác nhận khi rời trang có thay đổi chưa lưu.

### Trạng thái

`DRAFT, PUBLISHED, ASSIGNED, DRIVER_ARRIVED, PICKED_UP, IN_TRANSIT, DELIVERED, COMPLETED, CANCELLED, EXPIRED` được định nghĩa cùng bảng chuyển trạng thái (`ShipmentStatus`). Sprint 3 chỉ thực hiện `DRAFT → PUBLISHED`, `DRAFT → CANCELLED`, `PUBLISHED → CANCELLED`. Mọi chuyển trạng thái khác (vd. `CANCELLED → PUBLISHED`, `COMPLETED → CANCELLED`, `PUBLISHED → COMPLETED`) bị từ chối 409. Mỗi lần đổi trạng thái ghi một dòng `shipment_status_histories` (người đổi, lý do); bảng này chỉ thêm, không sửa/xóa.

- **Sửa**: chỉ đơn `DRAFT` của chính mình; `PUT` thay toàn bộ điểm dừng, hàng hóa, dịch vụ (ảnh giữ nguyên) và yêu cầu `version` đã đọc (optimistic locking, lệch phiên bản → 409). *Quyết định*: đơn đã đăng không sửa được trong Sprint 3 (theo mục 6.2); khách hủy rồi tạo đơn mới.
- **Đăng**: cần ≥ 1 điểm lấy, ≥ 1 điểm giao (điểm đầu là điểm lấy), ≥ 1 dòng hàng có đủ kích thước, tổng trọng lượng > 0, thời gian lấy hàng sau hiện tại ít nhất `SHIPMENT_MIN_PICKUP_LEAD` (15 phút), danh mục còn hiệu lực. Không gán tài xế, không tạo giá. Database cũng chặn `pickup_time < published_at`.
- **Hủy**: chỉ `DRAFT`/`PUBLISHED`, lý do 5–500 ký tự.
- **Xóa**: chỉ `DRAFT`, xóa mềm (`deleted_at`) và xóa ảnh trên MinIO sau khi transaction commit.
- Đơn của người khác luôn trả **404**; tài xế bị chặn **403** khỏi `/shipments/**` (Sprint 5 sẽ có API riêng chỉ lộ các trường cần thiết); admin xem được, không thao tác thay khách.

### Công thức hàng hóa (BigDecimal, máy chủ tính lại mỗi lần lưu)

```
Tổng trọng lượng dòng  = Số kiện × Kg/kiện                       (kg, 2 chữ số thập phân)
Thể tích 1 kiện        = Dài × Rộng × Cao / 1.000.000             (cm → m³)
Tổng thể tích dòng     = Số kiện × Thể tích 1 kiện                 (m³, 6 chữ số, làm tròn HALF_UP)
Tổng đơn               = Σ các dòng
```

Các giá trị `totalWeightKg`, `totalVolumeM3`, `customerId`, `status`, `estimatedPrice` do client gửi đều bị bỏ qua. Dòng hàng chưa có kích thước không cộng vào thể tích và phải bổ sung trước khi đăng. Ví dụ trong đề (10×20 kg 50×40×30, 2×35 kg 120×60×75, 1×60 kg 70×70×180) cho **330 kg, 2,562 m³** — có test cả backend và frontend.

### Cảnh báo phương tiện

Phản hồi đơn có `warnings` (chỉ cảnh báo, không chặn): `VEHICLE_PAYLOAD_INSUFFICIENT`, `MINIMUM_PAYLOAD_BELOW_WEIGHT`, `VEHICLE_BELOW_MINIMUM_PAYLOAD`, `VOLUME_EXCEEDS_CARGO`, `ITEM_EXCEEDS_CARGO_SIZE`, `DIMENSIONS_MISSING`. Tải trọng trong danh mục là **danh nghĩa**; hệ thống không bao giờ khẳng định một xe phù hợp hay hợp lệ. Việc ghép xe ở Sprint 5 phải kiểm tra tải trọng thực tế của xe đã duyệt và quy định pháp luật.

### Danh mục (`/catalogs/*`) và Redis

Bảng `item_categories`, `vehicle_types` (500 kg … trên 15 tấn), `vehicle_body_types`, `shipment_service_definitions` (+ `shipment_service_options`) được seed trong V3. Frontend lấy danh mục từ API, không giữ danh sách riêng; backend validate theo cùng dữ liệu. Dịch vụ có kiểu giá trị `BOOLEAN | OPTION | NUMBER | TEXT` và `exclusive_group` (vd. có/không có thang máy). Tên dịch vụ lưu vào đơn được lấy từ danh mục, không từ request.

Cache: JSON trong Redis, key `catalog:v1:*`, TTL `CATALOG_CACHE_TTL` (mặc định 1h). Admin bật/tắt mục qua `PATCH /admin/catalogs/{catalog}/{code}` → cache bị xóa **sau khi commit**; `POST /admin/catalogs/cache/evict` dùng khi sửa danh mục trực tiếp trong DB. Redis lỗi → đọc thẳng PostgreSQL, đơn hàng không bị ảnh hưởng.

### Ảnh hàng hóa và lưu trữ

- `StorageService` (put/get/delete/list) với `S3StorageService` (giao thức S3, cấu hình ở mục Sprint 8) và `DisabledStorageService` khi `STORAGE_PROVIDER=none` — lúc đó upload trả **503**, không giả thành công.
- Chỉ chủ đơn, chỉ khi `DRAFT`, tối đa 10 ảnh/đơn, 5 MB/ảnh (413). Định dạng xác định bằng **magic bytes** (JPEG/PNG/WebP), không dựa vào tên hay Content-Type (sai → 415).
- Object key do máy chủ sinh: `shipments/{shipmentId}/{uuid}.{ext}`; tên tệp gốc chỉ làm tên hiển thị đã làm sạch, không bao giờ dùng làm đường dẫn.
- Bucket riêng tư; ảnh được trả qua `GET /shipments/{id}/attachments/{aid}/content` sau khi kiểm tra quyền (`Cache-Control: private`, `nosniff`). Client không thấy endpoint, bucket, key hay credential MinIO.
- **Upload theo stream, không giữ transaction**: (1) kiểm tra quyền/trạng thái/số ảnh trong transaction chỉ đọc; (2) đọc 16 byte đầu để kiểm tra magic bytes rồi stream phần còn lại thẳng lên MinIO (không đọc cả tệp vào bộ nhớ, không giữ kết nối DB hay khóa dòng); (3) khóa dòng đơn, **kiểm tra lại** (đơn có thể vừa được đăng/hủy, ảnh thứ 11 từ tab khác) rồi ghi metadata. Bước 3 lỗi → xóa object ngay; nếu MinIO cũng lỗi → đưa vào hàng đợi xóa; nếu cả DB lỗi → job dọn object mồ côi sẽ tìm thấy. Ảnh chuyến đi (Sprint 6) dùng chung pipeline.
- **Hàng đợi xóa** (`storage_deletion_tasks`): xóa ảnh, xóa nháp, **hủy đơn** (ảnh hàng hóa của đơn bị hủy được xóa metadata và đưa vào hàng đợi), bù trừ upload lỗi, object mồ côi. Task được ghi **trong cùng transaction** với thay đổi DB nên rollback thì không xóa gì; sau commit thử xóa ngay, lỗi thì job (`STORAGE_CLEANUP_RETRY_INTERVAL`) thử lại với backoff 1, 2, 4… phút (tối đa 6 giờ/lần, `STORAGE_CLEANUP_MAX_ATTEMPTS` lần rồi `FAILED` + log ERROR). Trước khi xóa luôn kiểm tra không còn dòng ảnh nào trỏ tới key (`SKIPPED` nếu còn). Nhiều instance dùng `SKIP LOCKED`, không xử lý trùng.
- **Dọn object mồ côi** (`OrphanObjectSweeper`, mỗi `STORAGE_ORPHAN_INTERVAL`): chỉ xét key dưới `shipments/`, chỉ object cũ hơn `STORAGE_ORPHAN_MIN_AGE` (mặc định 24h, không đụng upload đang diễn ra); hỏi DB thất bại → dừng, **không coi lỗi là "không có metadata"**; nếu hơn 50% một lô trông như mồ côi → dừng và log ERROR (dấu hiệu trỏ nhầm DB/bucket); tối đa `STORAGE_ORPHAN_MAX_DELETES` object mỗi lượt, quét tiếp từ vị trí lần trước; MinIO lỗi → bỏ lượt, lượt sau thử lại. **Mặc định dry-run** (`STORAGE_ORPHAN_DRY_RUN=true`): chỉ log key sẽ xóa; đặt `false` sau khi kiểm tra log.
- **Tài khoản MinIO**: service `minio-init` (chạy một lần bằng root) tạo bucket riêng tư, policy `truckgo-app` (chỉ `GetObject/PutObject/DeleteObject/ListBucket…` trên đúng bucket) và user ứng dụng `MINIO_APP_ACCESS_KEY`/`MINIO_APP_SECRET_KEY`. Backend **chỉ nhận user ứng dụng**, không có quyền quản trị, không tạo được bucket khác hay mở bucket public (đã kiểm chứng bằng `mc`). Policy: `infra/minio/truckgo-app-policy.json`. Production dùng cùng policy với MinIO/S3 riêng của bạn.
- nginx cho phép body tới 6 MB trên `/api/` (mặc định 1 MB sẽ chặn ảnh).
- Image MinIO chính thức không còn tải được từ Docker Hub/quay.io; Compose và Testcontainers dùng bản build MinIO của Chainguard, pin theo digest.

### Bản đồ và geocoding (miễn phí, OpenStreetMap)

Không cần API key. Ba dịch vụ dùng dữ liệu OpenStreetMap, cấu hình bằng biến môi trường:

| Việc | Mặc định khi bật | Biến | Ghi chú |
|---|---|---|---|
| Tìm địa chỉ / tọa độ | Photon `photon.komoot.io` | `MAPS_GEOCODING_PROVIDER=photon` (`osm` = Nominatim, `google` = Google, `none` = nhập tay) | Server công cộng: dùng nhẹ |
| Bản đồ trên trình duyệt | Tile `tile.openstreetmap.de` + Leaflet | `MAPS_TILE_URL`, `MAPS_TILE_ATTRIBUTION` | Bắt buộc ghi "© OpenStreetMap contributors" (đã hiển thị) |
| Quãng đường cho báo giá | OSRM `router.project-osrm.org` | `MAPS_ROUTE_PROVIDER=osrm` | Cần tọa độ mọi điểm dừng; server demo |

Tuân thủ chính sách dùng miễn phí: User-Agent định danh ứng dụng (`MAPS_OSM_USER_AGENT`), tối đa ~1 request/giây cho **toàn ứng dụng** (khóa Redis dùng chung giữa các instance, mất Redis thì giới hạn trong instance), kết quả được cache 24h, chỉ tìm khi người dùng bấm "Tìm" (không gợi ý theo từng phím). Khi lưu lượng lớn, tự host Photon/Nominatim/OSRM/tile server và đổi URL (`MAPS_PHOTON_URL`, `MAPS_NOMINATIM_URL`, `MAPS_OSRM_URL`, `MAPS_TILE_URL`). Lưu ý: ở một số mạng tên miền `openstreetmap.org` không phân giải được (đã gặp khi phát triển), nên mặc định dùng Photon và tile `openstreetmap.de`. CARTO basemaps hiện yêu cầu API key nên không dùng.

**Không bao giờ tự đoán tọa độ:**
- Lưu đơn **không** gọi dịch vụ bản đồ (lưu ~0,1s). Sau khi commit, một worker nền (1 luồng) điền tọa độ cho điểm dừng còn trống, chỉ khi kết quả **khớp đúng số nhà và tên đường** người dùng nhập (Photon tìm kiếm mờ: "Số 5 Hoàng Quốc Việt, Hà Nội" có thể trả về một trường học ở Bắc Ninh — kết quả như vậy bị hạ xuống "chỉ gần đúng" và không được dùng). Câu lệnh cập nhật có điều kiện: chỉ ghi khi điểm vẫn chưa có tọa độ **và** địa chỉ chưa bị sửa — không ghi đè dữ liệu người dùng.
- Kết quả được kiểm tra: tọa độ hợp lệ, không phải (0,0), trong vùng phục vụ (`MAPS_SERVICE_MIN/MAX_LAT/LNG`, mặc định Việt Nam).
- Bước Địa điểm: ô "Tìm địa chỉ trên bản đồ"/"Dùng địa chỉ đã nhập", gợi ý kèm mức độ ("Khớp số nhà", "Chỉ gần đúng – kiểm tra trên bản đồ"…) và **bản đồ nhỏ** của điểm đã chọn. Chọn gợi ý chỉ điền tọa độ, không sửa ô địa chỉ; thay tọa độ đã nhập phải xác nhận; chọn gợi ý gần đúng thì hiện cảnh báo kiểm tra trên bản đồ.
- Trang theo dõi chuyến (khách) và dẫn đường (tài xế) vẽ vị trí tài xế và các điểm dừng có tọa độ trên bản đồ Leaflet; điểm chưa có tọa độ chỉ hiện trong danh sách.
- Leaflet được tải lười (chỉ trang có bản đồ mới tải). `MAP_PROVIDER` vẫn là abstraction nếu muốn đổi sang Google Maps/Mapbox.
- API: `GET /api/v1/geo/status` → `{provider, enabled, tiles, routeProvider}`; `GET /api/v1/geo/search?q=&limit=`; `503 GEOCODING_DISABLED`/`GEOCODING_UNAVAILABLE`; mỗi người dùng tối đa `MAPS_GEOCODING_SEARCHES_PER_MINUTE` lượt/phút.

### API đơn vận chuyển (`/api/v1`)

| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| POST | `/shipments/draft` | CUSTOMER | Tạo đơn nháp (201) |
| PUT | `/shipments/{id}/draft` | Chủ đơn | Cập nhật nháp, cần `version` |
| POST | `/shipments/{id}/publish` | Chủ đơn | Đăng đơn |
| POST | `/shipments/{id}/cancel` | Chủ đơn | `{reason}` |
| DELETE | `/shipments/{id}` | Chủ đơn | Xóa mềm đơn nháp |
| GET | `/shipments/my` | CUSTOMER | `page, size, status, keyword, fromDate, toDate, sortBy (createdAt, pickupTime, shipmentCode, totalWeightKg, status), sortDirection` |
| GET | `/shipments/{id}` | Chủ đơn, ADMIN | Chi tiết: điểm dừng, hàng, dịch vụ, ảnh, lịch sử, cảnh báo, `actions` |
| POST/GET | `/shipments/{id}/attachments` | Chủ đơn (POST), chủ đơn/ADMIN (GET) | Multipart `file` |
| DELETE | `/shipments/{id}/attachments/{aid}` | Chủ đơn | |
| GET | `/shipments/{id}/attachments/{aid}/content` | Chủ đơn, ADMIN | Nội dung ảnh |
| GET | `/catalogs/item-categories`, `/vehicle-types`, `/vehicle-body-types`, `/shipment-services` | Đã đăng nhập | Danh mục |
| GET | `/admin/shipments` | ADMIN | Tất cả đơn, cùng bộ lọc |
| PATCH | `/admin/catalogs/{catalog}/{code}` | ADMIN | `{active}` |
| POST | `/admin/catalogs/cache/evict` | ADMIN | Xóa cache danh mục |

Mã đơn dạng `TG<yyMMdd>-<6 ký tự>` theo ngày giờ Việt Nam, không dùng ký tự dễ nhầm (0/O, 1/I/L), unique trong DB, sinh lại khi trùng. Thời điểm lưu UTC (`TIMESTAMPTZ`), API trả ISO-8601 `Z`; bộ lọc ngày hiểu theo `SHIPMENT_BUSINESS_ZONE` (Asia/Ho_Chi_Minh).

Frontend: `/customer/shipments` (danh sách có tìm kiếm, lọc trạng thái/ngày, sắp xếp, phân trang, skeleton, trạng thái rỗng/lỗi), `/customer/shipments/create`, `/customer/shipments/:id`, `/customer/shipments/:id/edit`; admin `/admin/shipments`, `/admin/shipments/:id` (chỉ xem).

## Định giá vận chuyển (Sprint 4)

Mọi số tiền do **backend** tính và lưu; frontend chỉ hiển thị kết quả API và không bao giờ gửi giá lên. Nếu không đủ dữ liệu tin cậy, hệ thống **không bịa** quãng đường hay giá.

### Công thức

```
Tổng = Giá mở cửa + Phí quãng đường + Phụ phí khối lượng + Phụ phí thể tích + Phụ phí dịch vụ
     + Phụ phí điểm dừng + Phụ phí khung giờ + Phụ phí khác (+ bù giá tối thiểu, + điều chỉnh của ADMIN)

Giá mở cửa        = basePrice × số xe
Phí quãng đường   = max(0, km − includedDistanceKm) × số xe × pricePerKm
Phụ phí khối lượng = max(0, tổng kg − includedWeightKg × số xe) × pricePerExtraKg
Phụ phí thể tích  = max(0, tổng m³ − includedVolumeM3 × số xe) × pricePerExtraM3
Phụ phí điểm dừng = max(0, số điểm dừng − 2) × additionalStopPrice      (ngoài 1 điểm lấy + 1 điểm giao)
Phí dạng %        = % của (giá mở cửa + phí quãng đường)
```

Phí dịch vụ dùng **danh mục dịch vụ của Sprint 3** (không tạo danh sách mới): `FIXED` (cố định), `PERCENTAGE` (% cước vận chuyển), `PER_UNIT` (× giá trị số của dịch vụ, vd. số tầng; với dịch vụ khác là × số kiện), `PER_STOP` (× số điểm dừng), `FREE`. Phí cho một lựa chọn cụ thể (vd. `LOADING_SUPPORT=TEAM`) được ưu tiên hơn phí chung; dịch vụ chưa cấu hình phí hiển thị "Miễn phí". Khung giờ áp theo giờ lấy hàng (giờ Việt Nam), hỗ trợ ngày trong tuần và khung qua nửa đêm.

**Làm tròn**: chỉ dùng `BigDecimal`; tiền tệ VND; **mỗi dòng làm tròn tới đồng (HALF_UP)** và tổng = tổng các dòng đã làm tròn, nên tổng luôn khớp chi tiết (DB còn có `CHECK` tổng = tổng các thành phần). Ví dụ đề bài (100.000 + 20 km × 8.000 + 50.000 + 30.000 + 20.000) = **360.000 VNĐ** có test ở cả unit, integration và E2E.

### Quãng đường

`RouteDistanceService.calculateDistance(stops)`:
- `MAPS_ROUTE_PROVIDER=none` (mặc định) — `ManualRouteDistanceService`: không có quãng đường → báo giá `AWAITING_MANUAL_REVIEW`; ADMIN nhập quãng đường đã xác minh.
- `MAPS_ROUTE_PROVIDER=osrm` — OSRM (`OSRM_BASE_URL`, mặc định server công cộng miễn phí), cần tọa độ mọi điểm, tối đa 100 điểm, giới hạn ~1 request/giây tới server công cộng.
- `MAPS_ROUTE_PROVIDER=mapbox` — Mapbox Directions (`MAPBOX_ACCESS_TOKEN` bắt buộc), cần tọa độ, tối đa 25 điểm.
- `MAPS_ROUTE_PROVIDER=google` — Google Directions API, chế độ lái xe, đi qua các điểm theo thứ tự (origin → waypoints → destination), cộng mọi chặng; dùng tọa độ nếu khách nhập, nếu không dùng địa chỉ có cấu trúc. Timeout `MAPS_CONNECT_TIMEOUT`/`MAPS_READ_TIMEOUT`; lỗi, không có tuyến, key bị từ chối hoặc quãng đường bất hợp lý (> `MAPS_MAX_REASONABLE_KM`) → chờ ADMIN. Bật Directions API trong Google Cloud, giới hạn key theo API và IP máy chủ, đặt key qua biến môi trường `GOOGLE_MAPS_API_KEY`; key không bao giờ được ghi log.
- Không dùng khoảng cách đường chim bay để tính giá, **không tự chuyển sang provider khác** khi provider lỗi: báo giá vào `AWAITING_MANUAL_REVIEW` kèm mã lý do (`PROVIDER_ERROR`, `PROVIDER_QUOTA`, `PROVIDER_QUOTA_EXCEEDED`, `ROUTE_NOT_FOUND`, `MISSING_COORDINATES`, `TOO_MANY_STOPS`, `UNREASONABLE_DISTANCE`…).
- Timeout kết nối/đọc riêng; chỉ thử lại lỗi tạm thời (lỗi mạng, 5xx, `UNKNOWN_ERROR` của Google) tối đa `MAPS_ROUTE_MAX_ATTEMPTS` lần với backoff `MAPS_ROUTE_BACKOFF`; lỗi đầu vào (4xx, không có tuyến) không thử lại; 429/`OVER_QUERY_LIMIT` báo là hết quota. Mọi provider trả cùng một kết quả (`RouteDistanceResult`: km, phút, provider, mã lỗi). Key/token không bao giờ được ghi log.

#### Cache và quota tuyến đường

`GuardedRouteDistanceService` bọc provider thật:
- Khóa cache `route:v1:{provider}:{phiên bản cấu hình}:{sha256(tọa độ/địa chỉ theo đúng thứ tự điểm)}` — đổi thứ tự điểm là tuyến khác; phiên bản cấu hình gồm `MAPS_ROUTE_CACHE_VERSION` + endpoint provider, đổi một trong hai là vô hiệu toàn bộ cache cũ. TTL `MAPS_ROUTE_CACHE_TTL` (mặc định 7 ngày). **Chỉ cache kết quả thành công**, không cache lỗi.
- Single-flight: nhiều request cùng tuyến cùng lúc chỉ gọi provider một lần (trong instance bằng future dùng chung; giữa các instance bằng khóa Redis `SET NX`, request khác chờ cache tối đa `MAPS_ROUTE_CACHE_LOCK_WAIT`).
- Quota theo giờ/ngày (UTC) `MAPS_ROUTE_QUOTA_PER_HOUR` / `MAPS_ROUTE_QUOTA_PER_DAY`, đếm bằng Redis; vượt quota → không gọi provider, báo giá chờ ADMIN (`PROVIDER_QUOTA_EXCEEDED`).
- Redis lỗi → fail-open: bỏ cache, quota đếm trong bộ nhớ instance; vẫn tính được giá.
- Metric Micrometer: `truckgo.route.cache{result=hit|miss}`, `truckgo.route.provider.calls`, `truckgo.route.quota.refused`; log hit/miss ở mức DEBUG.

### Báo giá

Trạng thái `PENDING, CALCULATED, AWAITING_MANUAL_REVIEW, ACCEPTED, REJECTED, EXPIRED, SUPERSEDED` — tách biệt với trạng thái đơn.
- Mỗi lần tính giá tạo **phiên bản mới bất biến** (`<mã đơn>-Q<n>`) kèm các dòng chi tiết và **snapshot JSON** (đơn giá, dữ liệu đầu vào, tuyến đường). Phiên bản hiện hành trước đó chuyển `SUPERSEDED`; DB bảo đảm mỗi đơn chỉ có một báo giá hiện hành. Đổi bảng giá sau đó không ảnh hưởng báo giá cũ.
- Tạo phiên bản khóa dòng shipment (`SELECT … FOR UPDATE`) nên request đồng thời không tạo trùng phiên bản.
- Cần ADMIN khi: không có quãng đường tin cậy, không có bảng giá đang hiệu lực cho loại xe, hoặc xe khách chọn có tải trọng danh nghĩa nhỏ hơn hàng. Nếu khách để "hệ thống gợi ý", chọn loại xe nhỏ nhất có bảng giá và đủ tải trọng danh nghĩa.
- Đơn phải có kích thước mọi kiện hàng và thời gian lấy hàng mới tính giá được. Chỉ đơn `DRAFT`/`PUBLISHED` được báo giá.
- Báo giá `CALCULATED` hết hạn sau `QUOTE_VALIDITY` (mặc định 24h). `QuoteExpiryJob` chạy mỗi `QUOTE_EXPIRY_INTERVAL` (mặc định 5m, so sánh theo UTC), chuyển theo lô `QUOTE_EXPIRY_BATCH_SIZE` các báo giá `CALCULATED` quá hạn sang `EXPIRED` bằng một câu `UPDATE … WHERE id IN (SELECT … FOR UPDATE SKIP LOCKED)` — nhiều instance chạy cùng lúc không xử lý trùng, không đụng `ACCEPTED/REJECTED/SUPERSEDED`, không sửa snapshot/dòng giá, tăng `version` để thao tác cũ đang mở bị từ chối. Index một phần `idx_shipment_quotes_expiry`. Metric `truckgo.quotes.expired`. Đọc/xác nhận/từ chối vẫn kiểm tra hạn nên giữa hai lượt job API cũng trả `EXPIRED`. Tắt bằng `QUOTE_EXPIRY_JOB_ENABLED=false`.
- **Không tạo phiên bản thừa**: mỗi báo giá lưu `input_fingerprint` (điểm dừng + dịch vụ tại điểm, hàng hóa, dịch vụ, giờ lấy hàng, loại xe, bảng giá đang dùng, provider). Bấm "Tính giá" khi dữ liệu không đổi và báo giá hiện hành còn hiệu lực → trả lại báo giá đó (không tốn lượt, không gọi bản đồ).
- **Giới hạn tính giá**: mỗi đơn tối đa `QUOTE_PREVIEW_PER_SHIPMENT` phiên bản trong `QUOTE_PREVIEW_WINDOW` (5 / 10 phút), mỗi khách `QUOTE_PREVIEW_PER_CUSTOMER_HOUR` phiên bản/giờ (30). Đếm từ PostgreSQL (nguồn sự thật, đúng khi nhiều instance). Vượt → `429 Too Many Requests` + header `Retry-After` (giây); frontend hiện thông báo và khóa nút tới hết thời gian chờ.
- `ACCEPTED`: không tính lại, không điều chỉnh; tổng được ghi vào `shipments.estimated_price` (dùng cho Sprint 5). Nếu khách **sửa đơn nháp**, báo giá hiện hành (kể cả đã xác nhận) chuyển `SUPERSEDED` — số liệu cũ giữ nguyên — và khách phải báo giá lại.
- ADMIN `manual-adjustment`: quãng đường đã xác minh và/hoặc khoản điều chỉnh có dấu (giảm giá là số âm, tổng không được âm), **lý do bắt buộc**; tạo phiên bản mới, lưu người/thời điểm/lý do trên báo giá và trong `admin_audit_logs`. `recalculate` dùng bảng giá hiện hành và giữ quãng đường đã xác minh.

### Dịch vụ theo điểm dừng

Danh mục dịch vụ có thêm `applies_to` (`ORDER` / `STOP` / `BOTH`) và `stop_types` (`PICKUP` / `DELIVERY` / `ANY`). Mặc định sau migration V8: **Hỗ trợ bốc hàng** chọn được cho cả đơn hoặc từng **điểm lấy**, **Hỗ trợ dỡ hàng** cho cả đơn hoặc từng **điểm giao**; các dịch vụ khác giữ `ORDER`.
- Khách chọn trong bước **Địa điểm** ("Dịch vụ tại điểm này"), lưu ở `shipment_stop_services`. Backend kiểm tra dịch vụ có áp dụng cho loại điểm đó, giá trị hợp lệ, không trùng trong một điểm, và **không cho chọn cùng một dịch vụ vừa theo đơn vừa theo điểm** (chống tính hai lần).
- Giá: phí đã cấu hình của dịch vụ (cùng bảng phí dịch vụ của bảng giá) tính **một lần cho mỗi điểm đã chọn** — `FIXED`/`PER_STOP` = đơn giá × số điểm, `PERCENTAGE` = % cước vận chuyển × số điểm, `PER_UNIT` = đơn giá × giá trị số × số điểm. Dòng giá có `appliesTo: "STOP"` và `stopSequences` (vd. `[2, 3]`), cộng vào `serviceSurcharge`; dòng theo đơn có `appliesTo: "ORDER"`.
- Snapshot báo giá lưu dịch vụ của từng điểm (`seq:TYPE:CODE=VALUE`), nên báo giá cũ không đổi khi danh mục đổi. Đơn cũ (chỉ có dịch vụ theo đơn) tính giá như trước.
- Frontend: chi tiết báo giá tách **Phí theo đơn** và **Phí theo điểm dừng** (ghi rõ "Điểm 2, 3"); chi tiết đơn hiện dịch vụ của từng điểm.

### Bảng giá

Mỗi bảng giá thuộc một **loại xe** (`vehicle_types` của Sprint 3) với thời gian hiệu lực; tại một thời điểm chỉ một bảng giá đang bật cho mỗi loại xe (kiểm tra ở service và exclusion constraint `btree_gist`). Bảng giá hết hạn hoặc chưa tới hạn không được dùng. Không có giá nào được seed sẵn — ADMIN tạo tại `/admin/pricing`. Mọi thay đổi (kể cả phí dịch vụ) ghi `pricing_config_histories` với JSON trước/sau và người thực hiện. Bảng giá đang bật được cache Redis (`pricing:v1:active-configs`, TTL `PRICING_CACHE_TTL`), xóa cache sau khi commit thay đổi; Redis lỗi thì đọc PostgreSQL. Báo giá không bao giờ được cache.

### API định giá (`/api/v1`)

| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| POST | `/shipments/{id}/pricing/preview` | Chủ đơn | Tính giá, tạo phiên bản mới |
| GET | `/shipments/{id}/pricing` | Chủ đơn, ADMIN | Báo giá mới nhất (`data: null` nếu chưa có) |
| GET | `/shipments/{id}/pricing/history` | Chủ đơn, ADMIN | Các phiên bản |
| POST | `/shipments/{id}/pricing/accept` · `/reject` | Chủ đơn | `reject` nhận `{reason}` tuỳ chọn |
| GET/POST | `/admin/pricing-configs` | ADMIN | Danh sách (`vehicleTypeCode`, `active`, phân trang) / tạo |
| GET/PUT | `/admin/pricing-configs/{id}` | ADMIN | Chi tiết / cập nhật (cần `version`) |
| PATCH | `/admin/pricing-configs/{id}/activate` · `/deactivate` | ADMIN | |
| GET | `/admin/pricing-configs/{id}/history` | ADMIN | Lịch sử |
| GET/POST | `/admin/pricing-service-fees` | ADMIN | `?pricingConfigId=` / tạo |
| PUT/DELETE | `/admin/pricing-service-fees/{id}` | ADMIN | Cập nhật (cần `version`) / xóa mềm |
| GET | `/admin/quotes/pending`, `/admin/quotes/{id}` | ADMIN | Báo giá chờ xử lý / chi tiết kèm snapshot |
| POST | `/admin/quotes/{id}/manual-adjustment` · `/recalculate` | ADMIN | `{distanceKm?, adjustmentAmount?, reason}` |

Frontend: mục **Báo giá** trong chi tiết đơn (tính giá, phân tích chi tiết, hạn hiệu lực, xác nhận/từ chối có hộp thoại xác nhận, lịch sử, giải thích khi chờ ADMIN, không hiển thị giá khi API lỗi); ADMIN: `/admin/pricing`, `/admin/pricing/new`, `/admin/pricing/:id` (form có validation, phí dịch vụ, lịch sử), `/admin/quotes`.

### Cấu hình bảng giá lần đầu

1. Đăng nhập ADMIN → **Bảng giá** → **+ Tạo bảng giá**: chọn loại xe, thời gian hiệu lực, đơn giá; thêm khung giờ/phụ phí khác nếu cần.
2. Trong trang bảng giá vừa tạo, thêm **phí dịch vụ** cho các dịch vụ thu phí.
3. Lặp lại cho các loại xe đang phục vụ. Loại xe chưa có bảng giá → báo giá của khách vào **Báo giá chờ xử lý**.

## Marketplace tài xế (Sprint 5)

Tài xế tìm đơn đang mở, gửi yêu cầu nhận đơn bằng một xe của mình; khách hàng chọn đủ số tài xế đơn cần (mỗi tài xế một xe); đơn chuyển `PUBLISHED → ASSIGNED` khi đã đủ xe.

### Đơn nào lên Marketplace

Đơn `PUBLISHED` (chưa đủ xe), có **báo giá đã được khách xác nhận** (`ACCEPTED`) và còn trước **hạn nhận đơn** = giờ lấy hàng − `MARKETPLACE_APPLICATION_CUTOFF` (mặc định 1h). Đơn quá giờ lấy hàng mà chưa đủ tài xế được job định kỳ (`MARKETPLACE_EXPIRY_INTERVAL`, mặc định 5 phút) chuyển sang `EXPIRED`; yêu cầu đang chờ chuyển `EXPIRED` và mọi bên được thông báo.

Trước khi được chọn, tài xế chỉ thấy **khu vực** (tỉnh/quận/phường), không thấy địa chỉ chi tiết và số liên hệ; số điện thoại tài xế chỉ hiện cho khách sau khi khách chọn tài xế đó.

### Điều kiện nhận đơn

- Tài xế: hồ sơ `APPROVED`, tài khoản `ACTIVE`; tối đa `MARKETPLACE_MAX_PENDING_PER_DRIVER` (10) yêu cầu đang chờ; một yêu cầu đang hoạt động mỗi đơn; bị từ chối thì không gửi lại được, đã rút thì được gửi lại.
- Xe (của chính tài xế, `APPROVED`): đăng kiểm còn hạn tới ngày lấy hàng; tải trọng ≥ tổng khối lượng (đơn N xe: ≥ phần của mỗi xe = tổng / N) và ≥ tải trọng tối thiểu; **thuộc hạng xe khách chọn** (tải trọng lớn hơn hạng ngay dưới trong danh mục); thùng ≥ kích thước tối thiểu; từng kiện vừa thùng (được xoay); tổng thể tích (hoặc phần của mỗi xe) ≤ thể tích thùng; **loại thùng** đúng yêu cầu của đơn (xem dưới); không trùng lịch với chuyến khác của tài xế hoặc của xe. Lý do không đạt được trả về cho tài xế và cho khách.

### Đơn nhiều xe và phân công (`shipment_assignments`)

`vehicle_count` là số xe (mỗi xe một tài xế) cùng chở một đơn. Mỗi tài xế được chọn là **một dòng phân công** trong `shipment_assignments` (slot 1..N, trạng thái `ACTIVE` / `RELEASED` / `FINISHED`, khoảng bận `busy_period`). Đơn vẫn `PUBLISHED` (còn trên Marketplace, hiện "Cần N xe · đã có M") tới khi đủ N phân công thì chuyển `ASSIGNED`; khi đó các yêu cầu còn chờ bị từ chối ("Đơn đã đủ số xe cần").
- `shipments.assigned_driver_id/assigned_vehicle_id` giữ **phân công dẫn đầu** (slot nhỏ nhất): tài xế này thực hiện các bước chuyến của Sprint 6 (luồng chuyến không đổi). Tài xế các xe khác thấy địa chỉ/liên hệ trong yêu cầu của mình.
- Không vượt số xe: mọi thao tác giữ khóa dòng đơn và đếm phân công `ACTIVE`; unique index `(shipment_id, slot_no)`, `(shipment_id, driver_id)`, `(shipment_id, vehicle_id)` cho phân công `ACTIVE` là chốt cuối (một tài xế hay một xe không thể chiếm hai slot của cùng đơn).
- Đơn một xe giữ nguyên hành vi cũ. Migration V9 tạo phân công cho mọi đơn đã gán trước đó.
- Hết giờ lấy hàng mà chưa đủ xe: đơn `EXPIRED`, các phân công đã có được gỡ (người thực hiện: hệ thống), tài xế được báo.

### Chống trùng lịch tài xế và xe

Một phân công chiếm tài xế và xe trong `busy_period = [giờ lấy hàng, hạn giao + MARKETPLACE_SCHEDULE_BUFFER)` (không có hạn giao: giờ lấy + `MARKETPLACE_DEFAULT_TRIP_DURATION`, mặc định 8h; đệm mặc định 1h). PostgreSQL bảo đảm bằng **exclusion constraint** (`btree_gist`): `EXCLUDE USING gist (driver_id WITH =, busy_period WITH &&) WHERE (status = 'ACTIVE')`, tương tự cho `vehicle_id`. Hai request đồng thời gán cùng tài xế/xe vào hai chuyến chồng lấn (hai đơn khác nhau, hai khóa dòng khác nhau) không thể cùng commit. Trước đó ứng dụng kiểm tra để báo lỗi rõ ràng (`SCHEDULE_CONFLICT`, kèm mã đơn trùng): khi tài xế gửi yêu cầu, trong danh sách tài xế của khách và **lúc khách chọn**; đơn nhiều xe kiểm tra riêng từng tài xế và xe. Chuyến đã giao (`DELIVERED`) chuyển phân công sang `FINISHED`, tài xế/xe rảnh ngay. Phân công cũ đã trùng lịch từ trước V9 được giữ nhưng không chặn (`busy_period` NULL).

### Loại thùng xe

Dùng danh mục có sẵn `vehicle_body_types` (Thùng lửng, Thùng mui bạt, Thùng kín, Thùng đông lạnh, Container, Sàn phẳng); không tạo enum mới. `vehicles.body_type_code` (FK, không nhận `ANY`): tài xế bắt buộc khai báo khi đăng ký xe; xe đông lạnh phải có thùng đông lạnh, xe container phải là container. Đổi loại thùng của xe đã duyệt đưa xe về chờ duyệt; ADMIN thấy loại thùng khi duyệt. **Xe cũ chưa khai báo** giữ `NULL` (không tự gán): vẫn nhận đơn "Không yêu cầu" loại thùng, không nhận đơn yêu cầu loại thùng cụ thể và được nhắc khai báo; xe chưa khai báo không gửi duyệt được. Đơn yêu cầu loại thùng X cần xe khai báo đúng X; "Cần giữ lạnh" cần thùng đông lạnh.

### Gỡ / thay tài xế

Khách (chủ đơn) hoặc ADMIN gỡ một tài xế (`release`, **lý do bắt buộc**) hoặc thay bằng một tài xế đang chờ (`replace`), chỉ khi đơn `PUBLISHED`/`ASSIGNED` và chuyến chưa bắt đầu (chưa có điểm dừng nào được ghi nhận). `DRIVER_ARRIVED`, `PICKED_UP`, `IN_TRANSIT`… trả `TRIP_ALREADY_STARTED`; khi đang chạy chuyến xử lý theo quy trình sự cố của Sprint 6. Không sửa trực tiếp `assigned_driver_id`: phân công cũ chuyển `RELEASED` (người gỡ, thời điểm, lý do), yêu cầu của tài xế chuyển `RELEASED`, đơn đang `ASSIGNED` quay lại `PUBLISHED` (có lịch sử trạng thái) để tìm tài xế khác; tài xế mới qua đủ kiểm tra hồ sơ, xe, loại thùng và lịch. `shipment_assignment_histories` ghi `ASSIGNED` / `UNASSIGNED` / `REPLACED` kèm lý do và người thực hiện (hoặc tác vụ hệ thống); thao tác của ADMIN ghi thêm `admin_audit_logs`. Tài xế bị gỡ, và khách khi ADMIN gỡ, được thông báo.

### Audit: người dùng hay hệ thống

`shipment_status_histories` và `shipment_assignment_histories` có `actor_type` (`USER` / `SYSTEM`) và `system_actor` (tên tác vụ, vd. `marketplace-expiry-job`); `CHECK` bảo đảm `USER` có người thực hiện, `SYSTEM` thì không. Job hết hạn không còn ghi chủ đơn làm người thực hiện. Migration V9 sửa các dòng cũ do job này ghi (nhận diện đúng lý do "Hệ thống: quá giờ lấy hàng mà chưa chọn tài xế") thành `SYSTEM`; các dòng khác giữ nguyên.

### Chống gán trùng

`accept` khóa dòng đơn (`SELECT … FOR UPDATE`, dùng chung với gửi yêu cầu, hủy đơn và xác nhận báo giá), kiểm tra lại đơn/yêu cầu/tài xế/xe/lịch dưới khóa, chèn phân công (unique + exclusion constraints là chốt cuối), và khi đủ xe thì chuyển đơn bằng **câu lệnh cập nhật có điều kiện** (`… WHERE status = 'PUBLISHED' AND assigned_driver_id IS NULL`). Lịch sử trạng thái, lịch sử phân công và thông báo ghi trong cùng transaction. Test tích hợp: 6 lượt chọn đồng thời cho đơn một xe → đúng 1; 4 lượt cho xe cuối của đơn hai xe → đúng 1; cùng tài xế được hai khách chọn cùng lúc cho hai chuyến chồng lấn → 1 thành công, 1 `SCHEDULE_CONFLICT`.

Mã lỗi nghiệp vụ trả về ở `data.code`: `SHIPMENT_ALREADY_ASSIGNED`, `SHIPMENT_NOT_AVAILABLE`, `APPLICATION_NOT_PENDING`, `DRIVER_NOT_ELIGIBLE`, `VEHICLE_NOT_ELIGIBLE` (kèm `data.reasons`), `ALREADY_APPLIED`, `APPLICATION_REJECTED_BEFORE`, `APPLICATION_LIMIT_REACHED`, `SCHEDULE_CONFLICT` (kèm `data.reasons`), `DRIVER_ALREADY_ON_SHIPMENT`, `VEHICLE_ALREADY_ON_SHIPMENT`, `ASSIGNMENT_NOT_ACTIVE`, `TRIP_ALREADY_STARTED`.

### Thông báo realtime

PostgreSQL vẫn là bản lưu chính thức. Sau khi transaction commit, thông báo được publish lên Redis Pub/Sub (`truckgo:notifications`, mỗi tin ghi một người nhận); instance nào đang giữ luồng của người đó sẽ đẩy xuống. Không broadcast: mỗi người chỉ nhận thông báo của mình. Luồng `GET /notifications/stream` (SSE qua `fetch` có `Authorization`), sự kiện `notification` có `id`, heartbeat `NOTIFICATION_HEARTBEAT` (25s), đóng sau `NOTIFICATION_STREAM_TIMEOUT` (10 phút) để dùng token mới; client tự kết nối lại với backoff. Kết nối lại gửi `Last-Event-ID`, server **phát lại** các thông báo đã lưu sau id đó (tối đa `NOTIFICATION_REPLAY_LIMIT`), nên mất kết nối không mất thông báo; client loại trùng theo id. **Idempotent**: mỗi sự kiện nghiệp vụ có `event_key` (vd. `APPLICATION_ACCEPTED:<id>`), unique theo người nhận, nên sự kiện bị xử lý lại không tạo thông báo thứ hai. Redis lỗi: thông báo vẫn lưu, luồng trên chính instance vẫn nhận, nơi khác nhận khi kết nối lại hoặc polling. Frontend vẫn polling số chưa đọc mỗi 60s khi luồng đóng (5 phút khi luồng mở). Sự kiện: tài xế gửi/rút yêu cầu, khách chọn/từ chối, tài xế được chọn/không được chọn, đơn đủ tài xế, tài xế bị gỡ, đơn hết hạn/hủy, trạng thái chuyến.

### Cache

Trang danh sách Marketplace (dữ liệu chung, không có trạng thái riêng của tài xế) được cache trong Redis `MARKETPLACE_CACHE_TTL` (30s). Key có số thế hệ; đăng đơn, xác nhận giá, chọn tài xế (từng slot), gỡ/thay tài xế, hủy, hết hạn tăng thế hệ sau commit nên mọi trang cũ bị bỏ. Cache **không bao giờ** dùng để quyết định: gửi yêu cầu và phân công luôn đọc lại PostgreSQL dưới khóa. Redis lỗi thì đọc thẳng PostgreSQL.

### API Marketplace (`/api/v1`)

| Method | Endpoint | Vai trò | Mô tả |
|---|---|---|---|
| GET | `/driver/marketplace/shipments` | DRIVER | Đơn đang mở; lọc `keyword, pickupProvince, pickupDistrict, deliveryProvince, deliveryDistrict, vehicleTypeId, minPrice, maxPrice, minWeight, maxWeight, maxDistance`; `sortBy=pickupTime\|price\|distance\|weight\|publishedAt`, `sortDirection`, `page`, `size` |
| GET | `/driver/marketplace/shipments/{id}` | DRIVER | Chi tiết + xe của tôi có đạt không |
| POST | `/driver/marketplace/shipments/{id}/applications` | DRIVER | `{vehicleId, driverMessage}`; tài xế lấy từ JWT |
| GET | `/driver/applications/my`, `/driver/applications/{id}` | DRIVER | Yêu cầu của tôi |
| POST | `/driver/applications/{id}/withdraw` | DRIVER | Rút yêu cầu đang chờ |
| GET | `/customer/shipments/{id}/applications[/{applicationId}]` | CUSTOMER | Tài xế ứng tuyển (chủ đơn) |
| POST | `/customer/shipments/{id}/applications/{applicationId}/accept\|reject` | CUSTOMER | Chọn (một slot) / từ chối (`{reason}`) |
| GET | `/customer/shipments/{id}/assignments` | CUSTOMER | Số xe cần/đã có/còn thiếu, các phân công, lịch sử |
| POST | `/customer/shipments/{id}/assignments/{assignmentId}/release` | CUSTOMER | Gỡ tài xế `{reason}` (trước khi chuyến bắt đầu) |
| POST | `/customer/shipments/{id}/assignments/{assignmentId}/replace` | CUSTOMER | Thay bằng yêu cầu đang chờ `{applicationId, reason}` |
| GET | `/notifications`, `/notifications/unread-count` | Đã đăng nhập | Thông báo của tôi |
| GET | `/notifications/stream` | Đã đăng nhập | SSE realtime; `Last-Event-ID` để phát lại |
| PATCH | `/notifications/{id}/read`, `/notifications/read-all` | Đã đăng nhập | Đánh dấu đã đọc |
| GET | `/admin/marketplace/shipments` (`understaffed=true`: đơn chưa đủ tài xế), `/applications[/{id}]`, `/assignments` | ADMIN | Theo dõi |
| GET | `/admin/marketplace/shipments/{id}/assignments`, `/admin/marketplace/schedules?driverId&vehicleId&from&to` | ADMIN | Phân công của đơn; lịch bận tài xế/xe |
| POST | `/admin/marketplace/shipments/{id}/assignments/{assignmentId}/release\|replace` | ADMIN | Gỡ / thay tài xế (ghi audit) |

Giao diện: `/driver/marketplace`, `/driver/marketplace/:shipmentId`, `/driver/applications`, `/driver/applications/:applicationId`; trong chi tiết đơn của khách: "Tài xế muốn nhận đơn" (chọn nhiều tài xế, tiến độ) và "Phân công tài xế" (tiến độ, gỡ/thay có lý do, lịch sử); `/driver/vehicles` khai báo loại thùng và cảnh báo xe chưa khai báo; `/admin/marketplace` (lọc đơn chưa đủ tài xế, lịch sử có lý do và tác vụ hệ thống, tab "Lịch tài xế & xe"); ADMIN gỡ tài xế từ chi tiết đơn; chuông thông báo nhận realtime.

## Thực hiện chuyến và theo dõi GPS (Sprint 6)

### Vòng đời chuyến

`ASSIGNED → DRIVER_ARRIVED → PICKED_UP → IN_TRANSIT → DELIVERED → COMPLETED`, mỗi lần chỉ một bước. Không có API sửa trạng thái trực tiếp: mỗi hành động có endpoint riêng (`arrived`, `pickup`, `start`, `deliver`, `confirm-delivery`), chạy dưới **khóa dòng của đơn**, lấy tài xế từ JWT, kiểm tra đúng tài xế được phân công và đúng trạng thái hiện tại, rồi chuyển qua `ShipmentStatus.canTransitionTo`. Mỗi bước ghi thời điểm (`driver_arrived_at`…`completed_at`, có CHECK ở DB), lịch sử trạng thái, vị trí nếu có, thông báo cho bên liên quan và sự kiện realtime trong cùng transaction. Mã lỗi ở `data.code`: `INVALID_TRIP_STATUS`, `STOP_OUT_OF_ORDER`, `STOPS_INCOMPLETE`, `PHOTO_REQUIRED`, `TRACKING_NOT_ACTIVE`, `LOCATION_*`, `OTP_*`.

**Nhiều điểm dừng** (`shipment_stop_progress`): xử lý **đúng thứ tự** `sequence_no`. Điểm 1 (lấy hàng) gắn với `arrived`/`pickup`; các điểm giữa được xác nhận `stops/{stopId}/arrive` rồi `complete` khi đang vận chuyển; `deliver` hoàn tất điểm cuối và chỉ được phép khi mọi điểm trước đã xong. Không bỏ qua điểm (`SKIPPED` để dành cho quy trình duyệt sau này). Không tối ưu tuyến đường.

**Ảnh bằng chứng** (nhận hàng, giao hàng, sự cố) đi qua cùng pipeline MinIO của Sprint 3 (nhận dạng định dạng theo nội dung, giới hạn dung lượng, key ngẫu nhiên, đọc qua API có kiểm tra quyền). Bắt buộc ảnh giao hàng hay không: `TRIP_REQUIRE_DELIVERY_PHOTO`.

### GPS

- Chỉ nhận vị trí khi đơn `IN_TRANSIT`, phiên chia sẻ đang `ACTIVE`, từ đúng tài xế được phân công. Phiên bắt đầu khi `start`, kết thúc khi `deliver`/`confirm-delivery`/hủy đơn; tài xế có thể tạm dừng/tiếp tục.
- Kiểm tra: tọa độ, độ chính xác, tốc độ (km/h), hướng; thời điểm thiết bị trong khoảng `[now − TRACKING_MAX_AGE, now + TRACKING_MAX_FUTURE_SKEW]`; điểm trùng thời điểm hoặc cũ hơn điểm mới nhất bị bỏ qua (`accepted:false`); bước nhảy ngụ ý tốc độ > `TRACKING_MAX_SPEED_KMH` bị từ chối; mỗi chuyến tối đa 1 điểm/`TRACKING_MIN_INTERVAL` (Redis `SET NX PX`, mất Redis thì so với điểm cuối trong DB).
- Lưu: **PostgreSQL** `shipment_tracking_locations` là lịch sử chính (index theo đơn và thời gian, job xóa điểm của chuyến đã kết thúc sau `TRACKING_RETENTION`); **Redis** `truckgo:trip:{id}:latest-location` chỉ giữ điểm mới nhất (TTL), mất Redis thì đọc từ DB.
- Trạng thái hiển thị: `LIVE` (≤ `TRACKING_LIVE_THRESHOLD`), `STALE` (≤ `TRACKING_STALE_THRESHOLD`), `OFFLINE`, `PAUSED`, `NOT_STARTED`, `ENDED`. Tọa độ chỉ trả về khi đang vận chuyển và luôn kèm tuổi của điểm; sau khi giao/hoàn thành không trả vị trí. Không có ETA vì chưa có dữ liệu tuyến đường đủ tin cậy (`estimatedArrival: null`).
- Tần suất: server trả chính sách trong mỗi phản hồi (mặc định gửi 8s/lần khi chạy, 30s khi đứng yên, chỉ khi dịch chuyển ≥ 25m hoặc đến chu kỳ). Ứng dụng web xin quyền vị trí **chỉ khi tài xế bấm "Bắt đầu chia sẻ"**, dừng khi chuyến kết thúc hoặc đăng xuất. **Trình duyệt không gửi vị trí ổn định khi chạy nền/tắt màn hình**; giao diện nói rõ điều này. Tracking nền cần ứng dụng native (ngoài phạm vi).

### Realtime

SSE `GET /customer/shipments/{id}/tracking/stream` (sự kiện `status`, `location`): kiểm tra quyền sở hữu khi mở luồng, chỉ gửi sự kiện của đúng đơn, heartbeat `TRACKING_HEARTBEAT`, đóng sau `TRACKING_STREAM_TIMEOUT` để client mở lại với token mới. Sự kiện phát qua **Redis Pub/Sub** sau khi commit nên chạy được nhiều instance backend; mất Redis thì chỉ phát trong instance hiện tại. Frontend mở luồng bằng `fetch` kèm `Authorization` (EventSource không gửi được header), tự kết nối lại có backoff và **polling 15s** khi luồng chưa mở. nginx không cần cấu hình riêng (backend trả `X-Accel-Buffering: no`).

### Xác nhận giao hàng bằng OTP

Khi tài xế `deliver`, hệ thống sinh mã 6 số bằng `SecureRandom`, chỉ lưu **HMAC-SHA256** (khóa `TRIP_OTP_SECRET`, mặc định suy ra từ `JWT_SECRET`, gắn với id của lượt xác nhận), hết hạn sau `TRIP_OTP_TTL`, khóa sau `TRIP_OTP_MAX_ATTEMPTS` lần sai (lần sai được ghi lại kể cả khi request lỗi), gửi lại sau `TRIP_OTP_RESEND_COOLDOWN`, tối đa `TRIP_OTP_MAX_SENDS` lần. Không API nào trả mã. Mã được gửi qua `OtpSender`: mặc định **in-app** (thông báo riêng của khách hàng). Nội dung thông báo bị **xóa mã** ngay khi mã được dùng, bị thay hoặc hết hạn. Production nên thêm adapter SMS/Zalo bằng cách cài `OtpSender` và đặt `TRIP_OTP_CHANNEL`. Hiện chưa có adapter SMS.

### Sự cố

Tài xế báo sự cố (loại, mô tả, ảnh, vị trí) từ khi được phân công đến khi giao xong; khách hàng xem sự cố của đơn mình; ADMIN lọc theo loại/trạng thái/thời gian và chuyển `OPEN → IN_PROGRESS → RESOLVED/CANCELLED` (bắt buộc ghi chú khi đóng, có audit, thông báo khách và tài xế). Báo sự cố **không** tự hủy đơn hay đổi tài xế.

### Bản đồ

`MAP_PROVIDER` (frontend) là abstraction cho Google Maps/Mapbox. Chưa cấu hình key nên mặc định không vẽ bản đồ: hiển thị danh sách vị trí/điểm dừng thật và link "Xem bản đồ"/"Chỉ đường" mở Google Maps ngoài ứng dụng. Không tạo tọa độ giả; điểm dừng không có tọa độ chỉ hiện địa chỉ.

### API chuyến đi (`/api/v1`)

| Method | Endpoint | Vai trò | Mô tả |
|---|---|---|---|
| GET | `/driver/trips` | DRIVER | `view=ACTIVE\|UPCOMING\|COMPLETED\|INCIDENT\|ALL`, `status`, `fromDate`, `toDate`, `keyword`, `page`, `size` |
| GET | `/driver/trips/{id}` | DRIVER | Chi tiết, liên hệ, báo giá, điểm dừng, bước tiếp theo |
| POST | `/driver/trips/{id}/arrived\|pickup\|start\|deliver` | DRIVER | `{latitude, longitude, note, attachments}` (tùy chọn) |
| POST | `/driver/trips/{id}/stops/{stopId}/arrive\|complete` | DRIVER | Điểm dừng trung gian theo thứ tự |
| POST | `/driver/trips/{id}/location` | DRIVER | `{latitude, longitude, accuracy, speed, heading, recordedAt}` |
| POST | `/driver/trips/{id}/tracking/pause\|resume` | DRIVER | Tạm dừng/tiếp tục chia sẻ |
| POST | `/driver/trips/{id}/photos?purpose=PICKUP_PHOTO\|DELIVERY_PHOTO\|INCIDENT_PHOTO` | DRIVER | Multipart `file` |
| GET/POST | `/driver/trips/{id}/incidents` | DRIVER | Xem / báo sự cố |
| GET | `/driver/trips/{id}/tracking/history` | DRIVER | Lịch sử hành trình |
| GET | `/customer/shipments/{id}/trip`, `/tracking`, `/tracking/history`, `/tracking/stream`, `/incidents` | CUSTOMER (chủ đơn) | Theo dõi |
| POST | `/customer/shipments/{id}/confirm-delivery` | CUSTOMER | `{otp, note}` |
| POST | `/customer/shipments/{id}/delivery-otp/resend` | CUSTOMER | Gửi lại mã |
| GET | `/admin/trips/{id}`, `/admin/trips/{id}/tracking/history` | ADMIN | Theo dõi |
| GET/PATCH | `/admin/incidents`, `/admin/incidents/{id}` | ADMIN | Lọc / cập nhật `{status, note}` |

Giao diện: `/driver/trips`, `/driver/trips/:id`, `/driver/trips/:id/navigation`, `/driver/trips/:id/incidents`, `/customer/shipments/:id/tracking`, `/admin/incidents`, `/admin/incidents/:id`.

## Đánh giá tài xế và hoàn thiện

Toàn bộ các nhánh sprint (`sprint-1` … `sprint-6`, `*-completion`, `fix-gps-position-unavailable`) đã nằm trên **`main`** (lịch sử tuyến tính, không cần merge commit). CI chạy cho `main` và `sprint-*`.

### Đánh giá tài xế

- Chủ đơn đánh giá **từng tài xế đã thực hiện đơn** (phân công `FINISHED`; tài xế bị gỡ trước chuyến không được đánh giá) khi đơn ở `COMPLETED`, **1–5 sao** + nhận xét tối đa 500 ký tự, **một lần mỗi đơn và tài xế**, trong `RATING_WINDOW` (mặc định 30 ngày) kể từ lúc hoàn thành. Đánh giá không sửa/xóa được.
- Unique `(shipment_id, driver_id)` chặn gửi trùng khi hai request tới cùng lúc (`409 ALREADY_RATED`).
- Tài xế nhận thông báo realtime `DRIVER_RATED` và xem điểm trung bình + danh sách đánh giá tại `/driver/ratings` — **không lộ danh tính khách hàng**.
- Khi chọn tài xế, khách thấy điểm trung bình (làm tròn 1 chữ số) và số lượt đánh giá cạnh số chuyến đã hoàn thành (`DriverBrief.averageRating`, `ratingCount`).
- Mã lỗi: `SHIPMENT_NOT_COMPLETED` (409), `RATING_WINDOW_CLOSED` (409), `ALREADY_RATED` (409), `DRIVER_NOT_ON_SHIPMENT` (404). Đơn của người khác → 404; tài xế/admin gọi API của khách → 403.

| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| GET | `/customer/shipments/{id}/ratings` | Chủ đơn | Tài xế đã thực hiện đơn, đánh giá đã gửi, `canRate`, `rateUntil`, `closedReason` |
| POST | `/customer/shipments/{id}/ratings` | Chủ đơn | `{driverId, stars, comment?}` → 201 |
| GET | `/drivers/me/ratings?page=&size=` | `DRIVER` | `count`, `average`, danh sách đánh giá (mã đơn, sao, nhận xét, thời điểm) |

### Dọn phiên đăng nhập

Job `AuthSessionCleanupJob` (mỗi `SESSION_CLEANUP_INTERVAL`, mặc định 6h) xóa dòng `auth_sessions` đã **hết hạn quá `SESSION_CLEANUP_RETENTION`** (mặc định 30 ngày), theo lô `SESSION_CLEANUP_BATCH_SIZE` (mỗi lô một transaction, tối đa 50 lô mỗi lần chạy). Chỉ dựa vào `expires_at`: phiên `ROTATED`/bị thu hồi vẫn được giữ tới khi hết hạn nên phát hiện tái sử dụng token không bị ảnh hưởng. Liên kết `replaced_by_session_id` được gỡ trước khi xóa. Chạy an toàn trên nhiều instance.

### Admin đổi trạng thái người dùng

Trang **Quản trị → Người dùng** có nút *Tạm ngưng / Khóa / Mở khóa* cho khách hàng và tài xế (không áp dụng cho tài khoản quản trị hay chính mình), bắt buộc lý do 5–500 ký tự và xác nhận; khóa/tạm ngưng đăng xuất người dùng khỏi mọi thiết bị (API `POST /admin/users/{id}/status` có sẵn từ Sprint 2).

## Thanh toán, ví và đối soát (Sprint 7)

### Luồng tiền

1. Khách xác nhận nhận hàng (OTP) → đơn `COMPLETED`, `final_price` = giá đã xác nhận, hệ thống mở **một khoản thanh toán** (`shipment_payments`, trạng thái `PENDING`) với số tiền làm tròn đồng và **chụp lại tỉ lệ hoa hồng** hiện hành (`COMMISSION_RATE`, mặc định 10%). Khách nhận thông báo `PAYMENT_DUE`.
2. Khách trả bằng một trong hai cách:
   - **Tiền mặt cho tài xế** — tài xế chính bấm *Đã thu tiền mặt* (hoặc ADMIN ghi nhận thay) → `PAID`/`CASH`.
   - **Chuyển khoản** vào tài khoản TruckGo (`PLATFORM_BANK_*`, nội dung `TRUCKGO <mã đơn>`) rồi nhập mã giao dịch → `AWAITING_CONFIRMATION`; ADMIN đối chiếu sao kê và *Xác nhận* → `PAID`/`BANK_TRANSFER`, hoặc *Chưa nhận được* (bắt buộc lý do) → về `PENDING`, khách được báo để kiểm tra/báo lại.
3. Khi `PAID`, đơn được **quyết toán vào sổ cái** (`wallet_entries`, chỉ ghi thêm):
   - Mỗi tài xế đã chở đơn (phân công `FINISHED`; tài xế chính trước) nhận `EARNING` = phần chia − hoa hồng. Đơn nhiều xe chia đều theo đồng, phần dư cho tài xế chính; hoa hồng chia cùng cách nên tổng luôn khớp đúng khoản thanh toán.
   - Thu tiền mặt: tài xế thu ghi thêm `CASH_COLLECTED` = −toàn bộ số tiền. Kết quả: tài xế **nợ TruckGo phần hoa hồng** (số dư âm). Chuyển khoản: số dư dương = TruckGo nợ tài xế.
4. Số dư = tổng sổ cái. **Dương** → tài xế *yêu cầu rút tiền* (tối thiểu `PAYOUT_MINIMUM`, một yêu cầu chờ mỗi lúc, nhập ngân hàng/số tài khoản), ADMIN chuyển khoản rồi bấm *Đã chuyển tiền* kèm mã giao dịch → ghi `PAYOUT` âm; hoặc từ chối có lý do. **Âm** → tài xế nộp tiền cho TruckGo, ADMIN *Ghi nhận nộp tiền* (`DEPOSIT`). ADMIN có thể *Điều chỉnh* (±, bắt buộc ghi chú).

Không có tiền thật nào đi qua hệ thống: TruckGo chỉ **ghi nhận** các giao dịch ngân hàng/tiền mặt diễn ra bên ngoài. Cổng thanh toán online cần hợp đồng merchant nên chưa tích hợp.

### Toàn vẹn dữ liệu

- Dòng thanh toán bị khóa (`SELECT … FOR UPDATE`) và chỉ `PENDING`/`AWAITING_CONFIRMATION` mới sang `PAID` → mỗi đơn quyết toán **đúng một lần**; thêm unique index `(driver_id, shipment_id, entry_type)` trên sổ cái.
- Mọi biến động tiền của một tài xế (rút, nộp, điều chỉnh) khóa dòng `driver_profiles` trước, kiểm tra lại số dư rồi mới ghi; unique index một yêu cầu rút `REQUESTED` mỗi tài xế.
- `CHECK` dấu theo loại (`EARNING`/`DEPOSIT` > 0, `CASH_COLLECTED`/`PAYOUT` < 0), liên kết đơn/yêu cầu rút bắt buộc theo loại, số tiền nguyên đồng `NUMERIC(14,0)`.
- Thao tác ADMIN ghi `admin_audit_logs` trong cùng transaction. Khách không thấy hoa hồng; tài xế thấy phần của mình.

### Đối soát

Trang **Quản trị → Tài chính**: tổng hợp theo kỳ (ngày giờ Việt Nam, mặc định đầu tháng → hôm nay, tối đa 366 ngày): số đơn đã thanh toán, doanh thu, hoa hồng, tiền mặt/chuyển khoản, thu nhập đã ghi, đã chi trả, đã nộp, điều chỉnh; và hiện tại: đơn chưa thanh toán, chuyển khoản chờ xác nhận, TruckGo nợ tài xế / tài xế nợ TruckGo, yêu cầu rút đang chờ. Kèm danh sách số dư từng tài xế và **xuất CSV sổ cái** (UTF-8 BOM, chống chèn công thức).

### API (`/api/v1`)

| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| GET | `/customer/shipments/{id}/payment` | Chủ đơn | Số tiền, trạng thái, thông tin chuyển khoản |
| POST | `/customer/shipments/{id}/payment/transfer` | Chủ đơn | `{reference}` → `AWAITING_CONFIRMATION` |
| GET | `/driver/trips/{id}/payment` | Tài xế của đơn | Phần chia, hoa hồng, thu nhập của tôi |
| POST | `/driver/trips/{id}/payment/cash` | Tài xế chính | Xác nhận đã thu tiền mặt |
| GET | `/driver/wallet`, `/driver/wallet/entries`, `/driver/wallet/payouts` | `DRIVER` | Số dư, sổ cái, yêu cầu rút |
| POST | `/driver/wallet/payouts`, `/driver/wallet/payouts/{id}/cancel` | `DRIVER` | Yêu cầu / hủy rút tiền |
| GET | `/admin/payments?status=` | `ADMIN` | Khoản thanh toán |
| POST | `/admin/payments/{id}/confirm` · `/reject` · `/cash` | `ADMIN` | Xác nhận / từ chối chuyển khoản, ghi nhận tiền mặt |
| GET | `/admin/payouts?status=` | `ADMIN` | Yêu cầu rút tiền |
| POST | `/admin/payouts/{id}/pay` · `/reject` | `ADMIN` | Đã chi trả `{reference}` / từ chối `{reason}` |
| GET | `/admin/finance/summary?from=&to=` · `/balances?owing=` · `/ledger.csv?from=&to=` | `ADMIN` | Đối soát |
| GET | `/admin/finance/drivers/{driverId}/wallet` · `/entries` | `ADMIN` | Ví của một tài xế |
| POST | `/admin/finance/drivers/{driverId}/deposits` · `/adjustments` | `ADMIN` | `{amount, note}` |

Mã lỗi: `PAYMENT_ALREADY_PAID`, `PAYMENT_AWAITING_CONFIRMATION`, `PAYMENT_NOT_AWAITING_CONFIRMATION`, `NOT_LEAD_DRIVER` (403), `INSUFFICIENT_BALANCE`, `PAYOUT_BELOW_MINIMUM`, `PAYOUT_ALREADY_REQUESTED`, `PAYOUT_NOT_REQUESTED`, `INVALID_AMOUNT`, `INVALID_PERIOD`.

## Chat theo đơn (Sprint 7)

- Người tham gia: chủ đơn và mọi tài xế có phân công `ACTIVE`/`FINISHED` (tài xế bị gỡ mất quyền). ADMIN chỉ đọc.
- Nhắn được từ khi đơn có tài xế tới `CHAT_OPEN_AFTER_COMPLETION` (mặc định 7 ngày) sau khi hoàn thành; đơn hủy/hết hạn thì đóng (`CHAT_CLOSED`). Tin nhắn 1–1000 ký tự, không sửa/xóa; tối đa `CHAT_MAX_MESSAGES_PER_MINUTE` tin/phút/người (429).
- Đã đọc lưu theo người (`shipment_chat_reads`); chỉ **tin chưa đọc đầu tiên** của một loạt mới tạo thông báo `CHAT_MESSAGE`, tránh làm ngập chuông.
- Giao diện: khung chat trong chi tiết đơn (khách, admin chỉ đọc) và chi tiết chuyến (tài xế), tự làm mới mỗi 5 giây khi đang mở.

| Method | Path | Quyền |
|---|---|---|
| GET / POST | `/customer/shipments/{id}/chat` | Chủ đơn |
| GET / POST | `/driver/trips/{id}/chat` | Tài xế của đơn |
| POST | `/customer/shipments/{id}/chat/read`, `/driver/trips/{id}/chat/read` | Như trên |
| GET | `/admin/shipments/{id}/chat` | `ADMIN` (chỉ đọc) |

## Hoàn thiện bản web (Sprint 8)

### Lưu trữ tệp trên S3

Mọi ảnh/tệp (ảnh hàng, ảnh chuyến, giấy tờ tài xế, ảnh đại diện, ảnh chat, ảnh khiếu nại) đi qua `StorageService` → `S3StorageService` (giao thức S3 SigV4, dùng được với **AWS S3, Cloudflare R2, DigitalOcean Spaces, Wasabi, MinIO**). Bucket luôn riêng tư; API stream tệp sau khi kiểm tra quyền, client không thấy endpoint/bucket/key.

| Biến | Ví dụ AWS | Ví dụ R2 | Ghi chú |
|---|---|---|---|
| `STORAGE_PROVIDER` | `s3` | `s3` | `minio` vẫn được chấp nhận (bí danh); `none` = tắt upload (503) |
| `S3_ENDPOINT` | `https://s3.ap-southeast-1.amazonaws.com` | `https://<account>.r2.cloudflarestorage.com` | để trống trong Compose = MinIO đi kèm |
| `S3_REGION` | `ap-southeast-1` | `auto` | |
| `S3_BUCKET` / `S3_ACCESS_KEY` / `S3_SECRET_KEY` | | | key chỉ cần Get/Put/Delete/ListBucket trên đúng bucket |
| `S3_PATH_STYLE` | `false` | `true` | trống = tự chọn |
| `S3_KEY_PREFIX` | `truckgo/prod` | | dùng chung một bucket cho nhiều môi trường |
| `S3_CREATE_BUCKET` | `false` | `false` | `true` chỉ tiện cho môi trường thử |

Các biến `MINIO_*` cũ vẫn hoạt động (S3_* được ưu tiên). Dùng S3 bên ngoài thì có thể bỏ service `minio`/`minio-init` khỏi Compose.

### Tài khoản

- **Xác minh email/SĐT và quên mật khẩu** bằng mã 6 số (HMAC trong DB, dùng một lần, tối đa 5 lần nhập sai, hết hạn sau `ACCOUNT_CODE_TTL`, mã mới thay mã cũ, tối đa `ACCOUNT_MAX_CODES_PER_HOUR`/giờ). Mã gắn với đúng email/SĐT đã nhận; đổi liên hệ thì mã cũ vô hiệu. Màn hình: `/verify`, `/forgot-password`, nút "Xác minh" trong Hồ sơ.
- **Chống dò tài khoản**: các API yêu cầu mã luôn trả 202 như nhau; giới hạn theo IP và cooldown theo email/SĐT (kể cả khi không tồn tại). `ACCOUNT_REQUIRE_VERIFICATION=true`: tài khoản mới ở `PENDING_VERIFICATION`, phải nhập mã trước khi đăng nhập, và đăng ký bằng email/SĐT đã có trả cùng phản hồi như đăng ký mới (chủ tài khoản nhận thông báo).
- **Đặt lại mật khẩu** đăng xuất mọi thiết bị.
- **Thu hồi access token ngay**: mỗi request kiểm tra phiên (family) của token còn sống, nên logout/đặt lại mật khẩu/đăng xuất thiết bị có hiệu lực tức thì (không còn "tối đa 15 phút").
- **Thiết bị đang đăng nhập** (Hồ sơ): xem, đăng xuất từng thiết bị hoặc mọi thiết bị khác; tối đa `ACCOUNT_MAX_SESSIONS` thiết bị (cũ nhất bị đăng xuất).
- **Email/SMS**: `EMAIL_PROVIDER` = `log` (dev: ghi ra log backend) | `sendgrid` | `resend` | `none`; `SMS_PROVIDER` = `log` | `esms` (eSMS.vn) | `twilio` | `none`. Tin được gửi **sau khi transaction commit**, trên luồng nền, thử lại 1 lần; nhà cung cấp lỗi không làm hỏng request. Production phải đặt nhà cung cấp thật (backend cảnh báo nếu để `log` với profile `prod`). `TRIP_OTP_CHANNEL=sms`: mã nhận hàng gửi SMS cho khách **và mọi người nhận ở điểm giao**.

### Giấy tờ tài xế và ảnh đại diện

- Tài xế tải GPLX (trước/sau), CCCD; mỗi xe tải giấy đăng ký, đăng kiểm, bảo hiểm, ảnh xe. JPEG/PNG/WebP ≤ 5 MB, kiểm tra magic bytes. Mỗi ô một tệp; tải lại = thay (tệp cũ vào hàng đợi xóa).
- `DOCUMENTS_REQUIRED_FOR_REVIEW=true` (mặc định): chưa đủ giấy tờ bắt buộc thì không gửi duyệt được (`DOCUMENTS_MISSING`). Thay giấy tờ khi hồ sơ/xe đã duyệt → quay về chờ duyệt.
- Admin xem ảnh ngay trong màn hình duyệt tài xế/phương tiện. Chỉ chủ và admin xem được giấy tờ.
- Ảnh đại diện (≤ 2 MB) cho mọi người dùng; ảnh của **tài xế** hiển thị cho khách ở danh sách ứng tuyển/phân công.

### Ngoại lệ khi chạy chuyến

| Tình huống | Ai | Kết quả |
|---|---|---|
| Không phục vụ được điểm dừng trung gian | Tài xế, kèm lý do | Điểm `SKIPPED`, khách được báo, lịch sử ghi lý do |
| Không giao được ở điểm cuối | Tài xế, lý do + ảnh `FAILED_DELIVERY_PHOTO` | `IN_TRANSIT → DELIVERY_FAILED` |
| Chọn giao lại / hoàn hàng | Khách (hoặc admin) | `→ IN_TRANSIT` hoặc `→ RETURNING` |
| Đã mang hàng về điểm lấy | Tài xế (ảnh `RETURN_PHOTO`) | `RETURNING → RETURNED`: kết thúc chuyến, mở thanh toán như đơn hoàn thành |
| Hủy đơn đã có tài xế, trước khi tài xế đến | Khách | `ASSIGNED → CANCELLED`, tài xế được gỡ và báo |
| Hủy đơn đang chạy | Admin, kèm lý do | `→ CANCELLED`, gỡ tài xế, dừng GPS, ghi audit |
| Đổi tài xế giữa chuyến (hỏng xe…) | Admin | Phân công cũ `RELEASED`, tài xế/xe mới nhận cùng slot từ thời điểm hiện tại; kiểm tra duyệt, điều kiện xe, trùng lịch; tiến độ điểm dừng giữ nguyên |

**ETA cơ bản** cho khách: khoảng cách đường chim bay từ vị trí GPS mới nhất tới điểm kế tiếp × `app.tracking.eta-road-factor` (1,3) ở `eta-average-speed-kmh` (35 km/h); luôn ghi rõ là ước tính, không hiển thị khi mất tín hiệu.

### Khiếu nại và hoàn tiền

- Khách gửi khiếu nại (hàng hư/mất, trễ, tính sai, thái độ, thanh toán…) kèm tối đa 5 ảnh, từ khi có tài xế tới `DISPUTE_WINDOW` (30 ngày) sau khi đơn kết thúc; mỗi đơn một khiếu nại đang mở.
- Admin (`/admin/disputes`): tiếp nhận → giải quyết (có thể kèm hoàn tiền) hoặc từ chối; khách được báo từng bước.
- **Hoàn tiền** ghi nhận tiền đã trả lại ngoài hệ thống (tiền mặt/chuyển khoản + mã giao dịch); tổng hoàn không vượt số đã trả (khóa dòng thanh toán); tùy chọn trừ một phần vào ví tài xế (bút toán `ADJUSTMENT` âm). Khách thấy số đã hoàn trong phần thanh toán.

### Chat, đánh giá, dịch vụ theo điểm

- Chat đẩy realtime qua luồng SSE thông báo sẵn có (sự kiện `chat`), polling chỉ còn dự phòng 20 giây; gửi được ảnh (chỉ người trong cuộc và admin xem).
- Tài xế đánh giá khách sau chuyến hoàn thành (cùng thời hạn); tài xế thấy điểm trung bình của khách. Admin (`/admin/ratings`) ẩn/hiện đánh giá tài xế; đánh giá bị ẩn không hiển thị và không tính điểm.
- `/admin/services`: bật/tắt dịch vụ và chọn phạm vi cả đơn / từng điểm dừng (lấy hàng, giao hàng, mọi điểm).

### Thanh toán trực tuyến VNPay

`ONLINE_PAYMENT_PROVIDER=vnpay` + `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET` (đăng ký sandbox tại sandbox.vnpayment.vn), `VNPAY_RETURN_URL` (trang `/payment/vnpay-return` của web). Đăng ký IPN URL `{backend}/api/v1/payments/vnpay/ipn` trong cổng VNPay. Kết quả (IPN hoặc trang trả về) được kiểm tra chữ ký HMAC-SHA512, mã merchant, mã giao dịch và số tiền, áp dụng đúng một lần, rồi quyết toán như chuyển khoản. TruckGo không lưu dữ liệu thẻ.

### API mới (`/api/v1`)

| Nhóm | Endpoint |
|---|---|
| Tài khoản (công khai) | `GET /auth/options`, `POST /auth/verification/send`, `POST /auth/verification/confirm`, `POST /auth/password/forgot`, `POST /auth/password/reset` |
| Thiết bị | `GET /users/me/sessions`, `DELETE /users/me/sessions/{id}`, `POST /users/me/sessions/revoke-others` |
| Ảnh đại diện | `PUT/DELETE /users/me/avatar`, `GET /users/{id}/avatar` |
| Giấy tờ | `GET /drivers/me/documents`, `PUT/DELETE /drivers/me/documents/{type}`, `GET /drivers/me/documents/files/{id}`, `GET/PUT/DELETE /vehicles/{id}/documents[/{type}]`, ADMIN `GET /admin/drivers/{profileId}/documents`, `GET /admin/vehicles/{id}/documents`, `GET /admin/documents/{id}/content` |
| Chuyến | DRIVER `POST /driver/trips/{id}/stops/{stopId}/skip`, `POST /driver/trips/{id}/delivery-failed`, `POST /driver/trips/{id}/returned`; CUSTOMER `POST /customer/shipments/{id}/delivery-failure/decision`; ADMIN `POST /admin/trips/{id}/delivery-failure/decision`, `POST /admin/trips/{id}/cancel`, `GET /admin/trips/{id}/handover-candidates`, `POST /admin/trips/{id}/handover` |
| Khiếu nại/hoàn tiền | CUSTOMER `POST /customer/shipments/{id}/disputes/photos`, `GET/POST /customer/shipments/{id}/disputes`, `GET /customer/shipments/{id}/refunds`; ADMIN `GET /admin/disputes`, `POST /admin/disputes/{id}/review`, `POST /admin/disputes/{id}/resolve`, `GET/POST /admin/payments/{id}/refunds` |
| Chat | `POST …/chat/images` (multipart), `GET …/chat/images/{attachmentId}` |
| Đánh giá | DRIVER `GET/POST /driver/trips/{id}/customer-rating`; ADMIN `GET /admin/ratings`, `POST /admin/ratings/{id}/hide`, `POST /admin/ratings/{id}/unhide` |
| Danh mục | ADMIN `GET /admin/catalogs/shipment-services`, `PATCH /admin/catalogs/shipment-services/{code}/scope` |
| VNPay | `GET /payments/online/options`, CUSTOMER `POST /customer/shipments/{id}/payment/online`, `GET /payments/vnpay/ipn`, `GET /payments/vnpay/return` |

Migration: **V12** (mã xác minh, lý do thu hồi phiên mới), **V13** (giấy tờ tài xế, ảnh đại diện), **V14** (trạng thái `DELIVERY_FAILED/RETURNING/RETURNED`, bỏ qua điểm dừng, loại ảnh mới, khiếu nại, hoàn tiền), **V15** (ảnh chat, đánh giá khách, ẩn đánh giá, giao dịch trực tuyến).

## Nghiệp vụ tài chính và đơn nhiều xe (Sprint 9)

### Hoa hồng theo loại xe / khu vực, chia thu nhập theo từng xe

- ADMIN `/admin/commission`: quy tắc theo loại xe, tỉnh/thành (theo điểm lấy hàng đầu tiên) hoặc cả hai. Quy tắc cụ thể nhất được dùng (loại xe + tỉnh → tỉnh → loại xe → quy tắc chung), không có thì dùng `COMMISSION_RATE`. Tên tỉnh được chuẩn hóa ("TP. HCM", "Thành phố Hồ Chí Minh" là một). Tỉ lệ được chốt vào khoản thanh toán khi mở (`commission_rule_id`), sửa quy tắc không ảnh hưởng khoản cũ.
- Đơn nhiều xe: `EARNING_SPLIT_MODE=PAYLOAD` (mặc định) chia doanh thu và hoa hồng theo tải trọng tối đa của xe mỗi tài xế đã chạy; `EQUAL` chia đều như trước. Phần lẻ về tài xế dẫn đầu, tổng luôn khớp đúng số tiền.

### Chuyến riêng cho mọi xe của đơn nhiều xe

- Mỗi xe phụ có chuyến riêng (`vehicle_legs`): đến điểm lấy → nhận hàng (ảnh) → vận chuyển (GPS riêng) → giao hàng (ảnh) → khách xác nhận bằng **mã OTP riêng của xe đó**. Tài xế xe phụ thấy mục "Xe của bạn trong đơn nhiều xe" ở `/driver/trips` và màn hình `/driver/legs/{id}`.
- Khách hàng và ADMIN thấy panel "Từng xe" trong chi tiết đơn: tiến trình, vị trí, ETA, ảnh của từng xe; khách nhập mã từng xe, ADMIN có thể "xác nhận thay" (bắt buộc lý do, ghi nhật ký).
- Đơn chỉ chuyển `COMPLETED` (và mở thanh toán) khi xe dẫn đầu **và** mọi xe phụ đã được xác nhận (`app.trip.confirm-every-vehicle=true`). Xe phụ chưa giao vẫn giữ lịch bận sau khi xe dẫn đầu giao xong.

### Thanh toán MoMo, ZaloPay và hoàn tiền qua cổng

- `ONLINE_PAYMENT_PROVIDER=vnpay,momo,zalopay` (chọn cổng muốn bật). Khách chọn cổng ở panel thanh toán. Cấu hình `MOMO_*` (All-In-One v2, IPN `{backend}/api/v1/payments/momo/ipn`, trang về `/payment/momo-return`) và `ZALOPAY_*` (callback `{backend}/api/v1/payments/zalopay/callback`, trang về `/payment/zalopay-return`). Chữ ký: MoMo HMAC-SHA256, ZaloPay key1/key2 HMAC-SHA256, VNPay HMAC-SHA512; đều kiểm tra mã giao dịch và số tiền, áp dụng đúng một lần. Khi chạy local, IPN/callback cần URL công khai (ví dụ ngrok); trang trả về vẫn áp dụng kết quả nếu IPN không tới.
- Hoàn tiền phương thức **ONLINE** (ADMIN, khi xử lý khiếu nại) gọi API hoàn tiền của đúng cổng đã thu (VNPay `merchant_webapi`, MoMo `/v2/gateway/api/refund`, ZaloPay `/v2/refund`). Cổng từ chối hoặc lỗi kết nối thì không ghi nhận gì; thành công thì lưu mã hoàn tiền của cổng (`gateway_refund_id`).

### Đối soát chuyển khoản tự động (SePay)

- Đăng ký webhook SePay tới `{backend}/api/v1/payments/sepay/webhook`, chứng thực "API Key" = `SEPAY_API_KEY`.
- Tiền vào có nội dung chứa `PLATFORM_TRANSFER_PREFIX` + mã đơn (chịu được việc ngân hàng bỏ dấu cách/gạch nối) **và** đúng số tiền → khoản thanh toán chuyển `PAID` ngay, quyết toán ví tài xế, báo khách. Mọi trường hợp khác (không có mã, sai số tiền, đơn đã trả) vào hàng chờ `/admin/bank-transfers` để khớp tay hoặc bỏ qua. Mỗi giao dịch SePay chỉ xử lý một lần.

### Hóa đơn điện tử

- Khách nhập thông tin xuất hóa đơn ở `/profile` (cá nhân, hoặc doanh nghiệp: tên, MST, địa chỉ), có thể bật tự xuất khi thanh toán xong; hoặc bấm "Xuất hóa đơn" ở đơn đã thanh toán. Giá đơn là giá đã gồm VAT (`EINVOICE_VAT_RATE`, mặc định 8%).
- `EINVOICE_PROVIDER=simulated` (mặc định dev): đánh số theo sequence, hóa đơn HTML in được, ghi rõ **"giả lập – không có giá trị pháp lý"**. ADMIN `/admin/invoices`: phát hành lại hóa đơn lỗi, hủy hóa đơn.
- Kết nối nhà cung cấp thật (Viettel S-Invoice, VNPT, MISA, BKAV…): viết một bean `EInvoiceProvider` (`issue`, `cancel`, `document`) bật theo `app.einvoice.provider=<mã>`; phần còn lại không phải đổi.

### ETA theo tuyến đường thật

- Khi có `MAPS_ROUTE_PROVIDER` (google/mapbox/osrm), ETA của xe dẫn đầu và từng xe phụ dùng quãng đường và thời gian lái xe thực tế của nhà cung cấp (có cache và quota sẵn có). Kết quả được dùng lại khi xe còn trong `ETA_REROUTE_METERS` (500 m) và chưa quá `ETA_REFRESH` (3 phút) để tiết kiệm quota. Không có nhà cung cấp hoặc nhà cung cấp không trả lời → quay về ước tính đường chim bay, luôn ghi rõ cơ sở ước tính.

### API mới (`/api/v1`)

| Nhóm | Endpoint |
|---|---|
| Hoa hồng | ADMIN `GET/POST /admin/finance/commission-rules`, `PUT /admin/finance/commission-rules/{id}` |
| Xe phụ (tài xế) | `GET /driver/legs`, `GET /driver/legs/{shipmentId}`, `POST /driver/legs/{shipmentId}/{arrived, pickup, start, deliver, tracking-pause, tracking-resume}`, `POST /driver/legs/{shipmentId}/location`, `POST /driver/legs/{shipmentId}/photos`, `GET /driver/legs/{shipmentId}/photos/{id}/content` |
| Từng xe (khách/admin) | CUSTOMER `GET /customer/shipments/{id}/vehicles`, `POST …/vehicles/{legId}/confirm`, `POST …/vehicles/{legId}/otp/resend`, `GET …/vehicles/{legId}/tracking/history`; ADMIN `GET /admin/trips/{id}/vehicles`, `POST /admin/trips/{id}/vehicles/{legId}/force-confirm`, `GET …/tracking/history` |
| Cổng thanh toán | `POST /customer/shipments/{id}/payment/online?provider=VNPAY/MOMO/ZALOPAY`, `POST /payments/momo/ipn`, `GET /payments/momo/return`, `POST /payments/zalopay/callback`, `GET /payments/zalopay/return` |
| Đối soát | `POST /payments/sepay/webhook`; ADMIN `GET /admin/finance/bank-transfers[?status=]`, `GET /admin/finance/bank-transfers/summary`, `POST …/{id}/match`, `POST …/{id}/ignore` |
| Hóa đơn | CUSTOMER `GET/PUT /customer/invoice-profile`, `GET/POST /customer/shipments/{id}/invoice`; `GET /invoices/{id}/document`; ADMIN `GET /admin/invoices`, `POST /admin/invoices/{id}/retry`, `POST /admin/invoices/{id}/cancel` |

Migration: **V16** (quy tắc hoa hồng, `commission_rule_id`/`split_mode` trên thanh toán), **V17** (`vehicle_legs`, `vehicle_leg_locations`, `leg_id` cho ảnh mốc), **V18** (hoàn tiền qua cổng), **V19** (`bank_transfers`), **V20** (`invoice_profiles`, `einvoices`, sequence số hóa đơn).

## Cơ sở dữ liệu

Migration mới: `backend/src/main/resources/db/migration/V2__create_auth_user_driver_vehicle_tables.sql` (V1 giữ nguyên). Flyway tự chạy khi backend khởi động; database Sprint 1 chỉ có V1 nên V2 được áp dụng tiếp.

| Bảng | Nội dung chính |
|---|---|
| `users` | UUID, email/phone (unique, nullable, `CHECK` ít nhất một), `password_hash`, `role`, `status`, cờ xác minh, `last_login_at`, `version` (optimistic lock) |
| `auth_sessions` | `token_hash` (SHA-256, unique), `family_id`, `expires_at`, `revoked_at`, `revoke_reason`, `replaced_by_session_id`, `last_used_at`, `user_agent` |
| `driver_profiles` | `user_id` unique, `license_number` unique, `license_class`, `verification_status`, `rejection_reason`, `submitted_at`, `reviewed_at`, `reviewed_by` |
| `vehicles` | `driver_id` → `driver_profiles`, `plate_number` unique, kích thước/tải trọng `CHECK > 0`, `registration_expiry_date`, trạng thái duyệt |
| `admin_audit_logs` | `actor_id`, `action`, `target_type`, `target_id`, `details`, `created_at` |

**V3** `V3__create_shipment_management_tables.sql`: `shipments` (mã đơn unique, chủ đơn, trạng thái, lịch, yêu cầu xe, tổng `NUMERIC`, giá nullable, publish/cancel/soft delete, `version`), `shipment_stops` (PICKUP/DELIVERY, `sequence_no` unique theo đơn — không giới hạn 2 điểm), `shipment_items`, `shipment_services`, `shipment_attachments` (metadata), `shipment_status_histories`, cùng các bảng danh mục và dữ liệu seed. Ràng buộc: số kiện > 0, trọng lượng ≥ 0, kích thước > 0 khi có, vĩ độ ±90, kinh độ ±180, tổng không âm, hạn giao sau giờ lấy, đơn đã đăng phải có `pickup_time ≥ published_at`, đơn hủy phải có lý do, chỉ xóa mềm đơn nháp; index theo `customer_id, created_at`, `status, pickup_time`.

**V4** `V4__create_pricing_engine_tables.sql`: `pricing_configs` (theo `vehicle_types`, thời gian hiệu lực, exclusion constraint), `pricing_service_fees` (theo `shipment_service_definitions`/options), `pricing_time_rules`, `pricing_extra_fees`, `pricing_config_histories` (JSONB), `shipment_quotes` (unique `quote_code` và `(shipment_id, quote_version)`, unique index một báo giá hiện hành/đơn, `CHECK` tổng = tổng thành phần, snapshot JSONB), `shipment_quote_items` (số tiền nguyên đồng). Tiền dùng `NUMERIC`, thời gian `TIMESTAMPTZ`; báo giá không bao giờ bị xóa vật lý.

**V9** `V9__marketplace_completion.sql`: `shipment_assignments` (một dòng mỗi xe của đơn, slot, `busy_period TSTZRANGE`, exclusion constraint theo tài xế và theo xe, unique theo đơn), backfill phân công cho đơn đã gán; bỏ unique "một yêu cầu được chấp nhận mỗi đơn", thêm trạng thái yêu cầu `RELEASED`; `actor_type`/`system_actor` cho `shipment_status_histories` và `shipment_assignment_histories` (`changed_by`/`performed_by` cho phép NULL chỉ với `SYSTEM`); `assignment_id` và hành động `REPLACED` trong lịch sử phân công; `vehicles.body_type_code` (FK danh mục loại thùng, NULL = chưa khai báo); `notifications.event_key` unique theo người nhận.

**V10** `V10__driver_ratings.sql`: `driver_ratings` (đơn, tài xế, khách, `stars` 1–5 `CHECK`, `comment` ≤ 500, `created_at`; unique `(shipment_id, driver_id)`; index `(driver_id, created_at DESC)`).

**V11** `V11__payments_wallet_chat.sql`: `shipment_payments` (một dòng/đơn, `CHECK` trạng thái/phương thức/số tiền, backfill cho đơn đã `COMPLETED` với hoa hồng 10%), `driver_payouts` (unique một yêu cầu `REQUESTED`/tài xế), `wallet_entries` (sổ cái chỉ ghi thêm, `CHECK` dấu theo loại, unique theo tài xế-đơn-loại), `shipment_messages`, `shipment_chat_reads`.

Mọi thời điểm là `TIMESTAMPTZ` (UTC). Có index cho email, phone, role, status, driver_id, trạng thái duyệt + `submitted_at`. Không có xóa vật lý tài khoản; vô hiệu hóa bằng `SUSPENDED/LOCKED`.

## Cấu hình

Sao chép `.env.example` → `.env`. Biến mới của Sprint 2:

| Biến | Mặc định | Ghi chú |
|---|---|---|
| `JWT_SECRET` | rỗng | Base64, ≥ 32 byte: `openssl rand -base64 48`. **Bắt buộc ở prod** (không có thì không khởi động). Ở dev để rỗng → khóa ngẫu nhiên mỗi lần khởi động (mọi phiên mất khi restart). |
| `JWT_ISSUER` | `truckgo-api` | Claim `iss`, được kiểm tra |
| `JWT_ACCESS_TOKEN_TTL` | `15m` | |
| `REFRESH_TOKEN_TTL` | `7d` | |
| `REFRESH_REUSE_GRACE` | `10s` | Khoảng ân hạn cho refresh đồng thời |
| `REFRESH_COOKIE_SECURE` | `true` (dev: `false`) | **Prod từ chối khởi động nếu `false`** |
| `REFRESH_COOKIE_SAMESITE` | `Strict` | |
| `LOGIN_MAX_FAILURES` / `LOGIN_MAX_ATTEMPTS_PER_IP` / `LOGIN_RATE_LIMIT_WINDOW` | `5` / `30` / `15m` | |
| `LOGIN_RATE_LIMIT_ENABLED` | `true` | |
| `DRIVER_LICENSE_NUMBER_PATTERN`, `DRIVER_ALLOWED_LICENSE_CLASSES` | xem trên | |
| `ADMIN_BOOTSTRAP_EMAIL` / `_PASSWORD` / `_FULL_NAME` | rỗng | Chỉ dùng cho lệnh tạo admin |
| `STORAGE_PROVIDER` | `none` (Compose: `minio`) | `minio` hoặc `none` |
| `MINIO_ENDPOINT`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`, `MINIO_BUCKET`, `MINIO_REGION` | — / `truckgo-private` | Backend dùng; Compose lấy từ `MINIO_ROOT_USER`/`MINIO_ROOT_PASSWORD` |
| `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`, `MINIO_PORT` | `truckgo_minio`, `change_me_minio_local`, `9000` | Compose; cổng chỉ bind `127.0.0.1`. Production nên tạo user riêng chỉ có quyền trên bucket thay vì dùng root |
| `SHIPMENT_BUSINESS_ZONE` | `Asia/Ho_Chi_Minh` | Ngày trong mã đơn và bộ lọc |
| `SHIPMENT_MIN_PICKUP_LEAD` | `15m` | Khoảng cách tối thiểu từ lúc đăng tới giờ lấy hàng |
| `SHIPMENT_MAX_ATTACHMENT_SIZE`, `UPLOAD_MAX_FILE_SIZE`, `UPLOAD_MAX_REQUEST_SIZE` | `5MB`, `5MB`, `6MB` | Giới hạn ảnh |
| `CATALOG_CACHE_TTL` | `1h` | TTL cache danh mục |
| `MAPS_ROUTE_PROVIDER` | `none` | `none` (ADMIN xác minh quãng đường), `osrm`, `mapbox` hoặc `google` |
| `OSRM_BASE_URL` | `https://router.project-osrm.org` | Server OSRM (nên tự host cho production); `MAPS_OSRM_URL` cũ vẫn được đọc |
| `MAPBOX_ACCESS_TOKEN` / `MAPBOX_BASE_URL` | rỗng / `https://api.mapbox.com` | Bắt buộc khi `mapbox`; không commit |
| `MAPS_ROUTE_MAX_ATTEMPTS` / `MAPS_ROUTE_BACKOFF` | `2` / `300ms` | Số lần gọi tối đa (chỉ lỗi tạm thời) |
| `MAPS_ROUTE_CACHE_TTL` / `MAPS_ROUTE_CACHE_VERSION` / `MAPS_ROUTE_CACHE_LOCK_WAIT` | `7d` / `1` / `5s` | Cache tuyến đường; tăng version để xóa cache |
| `MAPS_ROUTE_QUOTA_PER_HOUR` / `MAPS_ROUTE_QUOTA_PER_DAY` | `500` / `5000` | Quota gọi provider |
| `QUOTE_EXPIRY_JOB_ENABLED` / `QUOTE_EXPIRY_INTERVAL` / `QUOTE_EXPIRY_BATCH_SIZE` | `true` / `5m` / `200` | Job hết hạn báo giá |
| `QUOTE_PREVIEW_PER_SHIPMENT` / `QUOTE_PREVIEW_WINDOW` / `QUOTE_PREVIEW_PER_CUSTOMER_HOUR` | `5` / `10m` / `30` | Giới hạn tính giá |
| `GOOGLE_MAPS_API_KEY` | rỗng | Bắt buộc khi `google`; không commit |
| `GOOGLE_DIRECTIONS_URL`, `MAPS_CONNECT_TIMEOUT`, `MAPS_READ_TIMEOUT`, `MAPS_MAX_REASONABLE_KM` | Google mặc định, `3s`, `5s`, `3000` | |
| `QUOTE_VALIDITY` | `24h` | Thời hạn báo giá đã tính |
| `PRICING_CACHE_TTL` | `10m` | TTL cache bảng giá đang bật |
| `MARKETPLACE_APPLICATION_CUTOFF` | `1h` | Ngừng nhận yêu cầu trước giờ lấy hàng bao lâu |
| `MARKETPLACE_MAX_PENDING_PER_DRIVER` | `10` | Số yêu cầu đang chờ tối đa của một tài xế |
| `MARKETPLACE_CACHE_TTL` | `30s` | TTL cache danh sách Marketplace |
| `MARKETPLACE_EXPIRY_INTERVAL` | `5m` | Chu kỳ job chuyển đơn quá hạn sang `EXPIRED` |
| `MARKETPLACE_SCHEDULE_BUFFER` / `MARKETPLACE_DEFAULT_TRIP_DURATION` | `1h` / `8h` | Khoảng đệm giữa hai chuyến; thời lượng chuyến khi đơn không có hạn giao |
| `NOTIFICATION_STREAM_TIMEOUT` / `NOTIFICATION_HEARTBEAT` / `NOTIFICATION_REPLAY_LIMIT` | `10m` / `25s` / `100` | Luồng thông báo realtime |
| `MAPS_GEOCODING_PROVIDER` | `none` | `google` bật tìm địa chỉ/geocoding (cần `GOOGLE_MAPS_API_KEY`) |
| `MAPS_CONNECT_TIMEOUT` / `MAPS_READ_TIMEOUT` | `3s` / `5s` | Timeout gọi Google (Directions và Geocoding) |
| `MAPS_GEOCODING_CACHE_TTL` / `MAPS_GEOCODING_SEARCHES_PER_MINUTE` | `24h` / `30` | Cache kết quả, giới hạn lượt tìm mỗi người dùng |
| `MAPS_SERVICE_MIN_LAT` … `MAPS_SERVICE_MAX_LNG` | Việt Nam | Vùng phục vụ; kết quả ngoài vùng bị loại |
| `MINIO_APP_ACCESS_KEY` / `MINIO_APP_SECRET_KEY` | `truckgo_app` / (đổi) | User MinIO của ứng dụng (tạo bởi `minio-init`), backend chỉ dùng user này |
| `STORAGE_CLEANUP_RETRY_INTERVAL` / `STORAGE_CLEANUP_MAX_ATTEMPTS` | `1m` / `20` | Chu kỳ và số lần thử lại xóa object |
| `STORAGE_ORPHAN_DRY_RUN` | `true` | Dọn object mồ côi chỉ ghi log cho tới khi đặt `false` |
| `STORAGE_ORPHAN_MIN_AGE` / `STORAGE_ORPHAN_INTERVAL` / `STORAGE_ORPHAN_MAX_DELETES` | `24h` / `6h` / `100` | Tuổi tối thiểu, chu kỳ, số object tối đa mỗi lượt |
| `TRIP_OTP_TTL` / `TRIP_OTP_MAX_ATTEMPTS` | `30m` / `5` | Hạn mã xác nhận, số lần nhập sai trước khi khóa |
| `TRIP_OTP_RESEND_COOLDOWN` / `TRIP_OTP_MAX_SENDS` | `60s` / `5` | Chờ giữa hai lần gửi, số lần gửi tối đa |
| `TRIP_OTP_SECRET` | (từ `JWT_SECRET`) | Khóa HMAC của mã đã lưu |
| `TRIP_OTP_CHANNEL` | `in-app` | Kênh gửi mã (`OtpSender`) |
| `TRIP_REQUIRE_DELIVERY_PHOTO` / `TRIP_MAX_PHOTOS` | `false` / `20` | Bắt buộc ảnh giao hàng, số ảnh tối đa mỗi chuyến |
| `TRACKING_MIN_INTERVAL` | `3s` | Khoảng cách tối thiểu giữa hai điểm GPS của một chuyến |
| `TRACKING_LIVE_THRESHOLD` / `TRACKING_STALE_THRESHOLD` | `60s` / `5m` | Ngưỡng LIVE / STALE (sau đó OFFLINE) |
| `TRACKING_MAX_FUTURE_SKEW` / `TRACKING_MAX_AGE` | `2m` / `10m` | Lệch giờ thiết bị chấp nhận được |
| `TRACKING_MAX_SPEED_KMH` | `200` | Bước nhảy nhanh hơn bị từ chối |
| `TRACKING_MOVING_INTERVAL` / `TRACKING_IDLE_INTERVAL` / `TRACKING_MIN_DISTANCE_METERS` | `8s` / `30s` / `25` | Chính sách gửi cho ứng dụng tài xế |
| `COMMISSION_RATE` | `0.10` | Hoa hồng nền tảng (0–1), chụp lại vào từng khoản thanh toán |
| `PAYOUT_MINIMUM` | `50000` | Số tiền rút tối thiểu (đồng) |
| `PLATFORM_BANK_NAME` / `PLATFORM_BANK_ACCOUNT_NUMBER` / `PLATFORM_BANK_ACCOUNT_HOLDER` | rỗng | Tài khoản nhận chuyển khoản; để trống số tài khoản thì ẩn lựa chọn chuyển khoản |
| `PLATFORM_TRANSFER_PREFIX` | `TRUCKGO` | Tiền tố nội dung chuyển khoản |
| `CHAT_OPEN_AFTER_COMPLETION` / `CHAT_MAX_MESSAGES_PER_MINUTE` | `7d` / `20` | Chat theo đơn |
| `RATING_WINDOW` | `30d` | Thời hạn khách đánh giá tài xế sau khi đơn hoàn thành |
| `SESSION_CLEANUP_ENABLED` / `SESSION_CLEANUP_RETENTION` / `SESSION_CLEANUP_INTERVAL` / `SESSION_CLEANUP_BATCH_SIZE` | `true` / `30d` / `6h` / `500` | Job xóa phiên refresh đã hết hạn |
| `TRACKING_LATEST_TTL` / `TRACKING_RETENTION` | `30m` / `90d` | TTL điểm mới nhất trong Redis, thời gian giữ lịch sử GPS của chuyến đã kết thúc |
| `TRACKING_STREAM_TIMEOUT` / `TRACKING_HEARTBEAT` | `10m` / `20s` | Vòng đời và heartbeat của luồng SSE |

Không commit `.env` hay secret thật.

### Cookie refresh token

- **Local HTTP (dev)**: `REFRESH_COOKIE_SECURE=false`, `SameSite=Strict`. Angular dev server (`npm start`) proxy `/api` sang `localhost:8080`, Compose dùng nginx — cả hai đều cùng origin với trình duyệt nên cookie Strict được gửi bình thường.
- **Production (HTTPS)**: `APP_ENV=prod`, `REFRESH_COOKIE_SECURE=true`, giữ `SameSite=Strict`, phục vụ SPA và API cùng domain (khuyến nghị, như nginx hiện tại).
- Nếu buộc phải tách domain (ví dụ `app.example.com` và `api.example.com` — vẫn *same-site*): giữ `Strict`/`Lax`, thêm origin SPA vào `CORS_ALLOWED_ORIGINS`. Khác site hoàn toàn mới cần `SameSite=None` + `Secure=true`. **Không tắt `Secure` ở production để chữa lỗi CORS.**

## Tạo tài khoản admin đầu tiên

Không có đăng ký công khai cho ADMIN và không có admin mặc định. Dùng lệnh one-shot (không khởi động web server, idempotent, không bao giờ "nâng quyền" tài khoản không phải admin đã dùng email đó; mật khẩu ≥ 12 ký tự, có chữ và số):

```bash
# Docker Compose (database đã chạy)
docker compose run --rm \
  -e ADMIN_BOOTSTRAP_EMAIL=admin@your-domain.vn \
  -e ADMIN_BOOTSTRAP_PASSWORD='<mật khẩu mạnh>' \
  -e ADMIN_BOOTSTRAP_FULL_NAME='Quản trị viên' \
  backend --bootstrap-admin

# Hoặc chạy trực tiếp từ backend/
ADMIN_BOOTSTRAP_EMAIL=... ADMIN_BOOTSTRAP_PASSWORD=... mvn spring-boot:run -Dspring-boot.run.arguments=--bootstrap-admin
```

Nên nhập mật khẩu từ secret manager/biến shell thay vì để trong lịch sử lệnh, và đổi mật khẩu sau lần đăng nhập đầu (`/profile`).

## Chạy ứng dụng

### Docker Compose

```bash
cp .env.example .env          # đặt POSTGRES_PASSWORD; với prod đặt JWT_SECRET, APP_ENV=prod, REFRESH_COOKIE_SECURE=true
docker compose up --build
```

- Frontend: http://localhost:4200 (`/login`, `/register`, `/customer/shipments`)
- MinIO API (chỉ localhost, dùng cho công cụ): http://127.0.0.1:9000 — bucket riêng tư, ảnh chỉ đọc được qua API
- API: http://localhost:8080/api/v1/health · Actuator: `/actuator/health` · Swagger (dev): `/swagger-ui.html`

Dừng bằng `docker compose down` (tránh `-v` nếu cần giữ dữ liệu).

### Chạy riêng frontend/backend

```bash
docker compose up -d postgres redis minio

# backend/ (JDK 21 + Maven 3.9+)
export APP_ENV=dev POSTGRES_HOST=localhost POSTGRES_PORT=5432 POSTGRES_DB=truckgo
export POSTGRES_USER=truckgo_app POSTGRES_PASSWORD=change_me_local_only REDIS_HOST=localhost REDIS_PORT=6379
export STORAGE_PROVIDER=minio MINIO_ENDPOINT=http://127.0.0.1:9000 MINIO_ACCESS_KEY=truckgo_minio MINIO_SECRET_KEY=change_me_minio_local
mvn spring-boot:run

# frontend/ (Node.js 24+)
npm install
npm start      # http://localhost:4200, proxy /api → localhost:8080
```

### Frontend

| Route | Quyền | Nội dung |
|---|---|---|
| `/register` (`?role=driver`) | khách | Đăng ký khách hàng/tài xế |
| `/login` | khách | Đăng nhập; điều hướng theo vai trò |
| `/profile` | đã đăng nhập | Hồ sơ, cập nhật, đổi mật khẩu |
| `/customer` | CUSTOMER | Khu vực khách hàng (đặt xe ở sprint sau) |
| `/driver/verification`, `/driver/profile`, `/driver/vehicles` | DRIVER | Trạng thái duyệt, GPLX, quản lý xe |
| `/admin/drivers`, `/admin/vehicles`, `/admin/users` | ADMIN | Duyệt/từ chối có bước xác nhận; danh sách người dùng |

Access token chỉ ở bộ nhớ (không localStorage/sessionStorage). Khi tải lại trang, `provideAppInitializer` gọi `/auth/refresh` một lần để khôi phục phiên trước khi guard chạy. Interceptor gắn Bearer token, khi gặp 401 thì refresh **một lần dùng chung** cho mọi request đồng thời, phát lại request đúng một lần; refresh thất bại → xóa trạng thái và về `/login`. Không refresh cho endpoint `/auth/*` hay request đã phát lại → không có vòng lặp.

## Kiểm thử

```bash
cd backend && mvn test          # unit + integration (Testcontainers PostgreSQL 17 + Redis 7 + MinIO, cần Docker)
cd frontend && npm test         # Vitest
cd frontend && npm run build    # production build
docker compose config -q
```

### E2E giao diện (Playwright + Chromium)

Bộ `frontend/e2e/` chạy **trong CI** (job E2E của `.github/workflows/ci.yml`: dựng stack Compose dùng một lần với mật khẩu ngẫu nhiên, Flyway chạy khi backend khởi động, cài Chromium, lưu báo cáo Playwright + screenshot/trace khi lỗi, `docker compose down -v` khi kết thúc; không dùng database thật nào). Bộ test điều khiển trình duyệt trên **stack thật** (nginx, API, PostgreSQL, Redis, MinIO) — không mock. Gồm: đăng ký từ trang chủ, đăng nhập, giữ phiên khi tải lại, sai mật khẩu; wizard 5 bước (chặn bước thiếu dữ liệu, thêm/xóa điểm giao, tổng 330 kg / 2,562 m³, tải ảnh và từ chối tệp giả, cảnh báo tải trọng, dịch vụ loại trừ nhau, xác nhận không có giá), đăng đơn, tìm/lọc, hủy có lý do; sửa và xóa nháp; hỏi xác nhận khi rời trang; màn hình 390px; khách khác không xem được đơn; admin chỉ xem.

Từ Sprint 8, chạy E2E cục bộ cần nới các giới hạn giống CI (trong `.env`): `DOCUMENTS_REQUIRED_FOR_REVIEW=false` (test tạo tài xế không tải giấy tờ), `ACCOUNT_REGISTER_PER_IP_PER_HOUR=1000`, `ACCOUNT_MAX_SESSIONS=0`, `LOGIN_MAX_ATTEMPTS_PER_IP=1000`.

```bash
docker compose up -d --build
# Admin cho test quyền quản trị (tuỳ chọn; thiếu thì test admin được skip)
docker compose run --rm -e ADMIN_BOOTSTRAP_EMAIL=admin@truckgo.local -e ADMIN_BOOTSTRAP_PASSWORD='<mật khẩu>' backend --bootstrap-admin

cd frontend
npm run e2e:install          # tải Chromium cho Playwright (một lần)
E2E_BASE_URL=http://localhost:4200 \
E2E_ADMIN_EMAIL=admin@truckgo.local E2E_ADMIN_PASSWORD='<mật khẩu>' \
npm run e2e                  # báo cáo HTML: npx playwright show-report
```

Test tự tạo tài khoản khách hàng với email ngẫu nhiên nên chạy lặp lại được trên cùng database; không nên chạy trên môi trường production.

- Định giá (`pricing.spec.ts`, `pricing-ui.spec.ts`): cần tài khoản admin; kiểm tra luồng quản trị viên nhập quãng đường nên **tự bỏ qua** khi stack bật định tuyến tự động (`MAPS_ROUTE_PROVIDER` ≠ `none`; CI dùng `none`). Mỗi spec tạm tắt bảng giá đang bật của một loại xe (1 tấn, 1,5 tấn), tự tạo bảng giá riêng và **bật lại bảng giá gốc khi kết thúc**, nên chạy được cả trên stack có bảng giá thật/mẫu. `pricing-ui.spec.ts` kiểm tra phân tích giá với phụ phí đêm và cuối tuần khớp số tính tay (640.175 VNĐ), từ chối/lịch sử, điều chỉnh giảm giá và xác nhận, sửa đơn sau khi xác nhận, định dạng số tiếng Việt và hiển thị 390px.
- Marketplace (`marketplace.spec.ts`): cần tài khoản admin; tạm tắt bảng giá xe 2,5 tấn rồi bật lại khi xong. Tạo đơn có giá đã xác nhận, hai tài xế được duyệt; kiểm tra lọc theo khu vực không dấu, ẩn địa chỉ trước khi được chọn, gửi yêu cầu có xác nhận, khách nhận thông báo và chọn một tài xế, tài xế được chọn thấy địa chỉ, tài xế còn lại "Không được chọn", admin thấy lịch sử phân công, màn hình 390px.
- Chuyến đi (`trips.spec.ts`): cần tài khoản admin; tạm tắt bảng giá xe 3,5 tấn rồi bật lại. Dùng **GPS giả lập của Chromium** (quyền `geolocation`): tài xế làm từng bước, bấm chia sẻ vị trí, khách thấy vị trí LIVE qua luồng SSE sau nginx và thấy vị trí mới khi xe di chuyển; báo sự cố và admin xử lý; nhập sai rồi đúng OTP (đọc từ hộp thông báo của khách) để hoàn thành.
- Ảnh (`photo-lifecycle.spec.ts`): hủy đơn có ảnh → ảnh biến mất trên giao diện, API danh sách rỗng và link nội dung cũ trả 404; bước Địa điểm báo "nhập địa chỉ thủ công" khi chưa cấu hình bản đồ; API geocoding không mở cho người chưa đăng nhập.
- Mỗi lượt chạy đăng nhập khoảng 50 lần từ cùng một IP. Với stack dành cho E2E, đặt `LOGIN_MAX_ATTEMPTS_PER_IP` cao (CI dùng 1000) để không bị chặn 429 khi chạy lặp; giữ giá trị mặc định cho môi trường thật.

Integration test tự bỏ qua nếu không có Docker (`@Testcontainers(disabledWithoutDocker = true)`). Unit test mock Redis; integration test dùng Redis thật.

Phạm vi đã kiểm thử: hash mật khẩu; đăng ký CUSTOMER/DRIVER; bỏ qua `role: ADMIN` từ client; trùng email/phone (409) và unique/check constraint ở DB; rollback user khi insert hồ sơ tài xế thất bại (trigger lỗi giả lập); Flyway V1→V2; đăng nhập email/SĐT, sai thông tin, tài khoản khóa; rate limit 429 qua Redis; cookie `HttpOnly/Secure/SameSite/Path`; refresh rotation, token đã thu hồi, phát hiện tái sử dụng, 4 luồng refresh đồng thời chỉ 1 thành công; logout; đổi mật khẩu thu hồi phiên khác; CSRF header/Origin; CORS preflight; 401/403; CUSTOMER/DRIVER bị chặn ở `/admin/**`; tài xế không đọc/sửa/gửi duyệt xe của người khác; tài xế không tự duyệt hồ sơ/xe; luồng duyệt/từ chối + audit; admin khóa người dùng. Frontend: validate form đăng ký, đăng nhập thành công/thất bại theo vai trò, interceptor gắn token / refresh dùng chung / không lặp, route guard, trang profile tải từ API, thao tác admin bị backend từ chối (403) không làm thay đổi danh sách.

Sprint 3 thêm (backend): tạo nháp; thiếu điểm lấy/giao/hàng bị từ chối; tổng trọng lượng/thể tích chính xác và bỏ qua giá trị client; khách A không xem/sửa/đăng/hủy/xóa đơn khách B (404); tài xế 403; admin chỉ xem; đăng thiếu dữ liệu; không đăng lại; không hủy đơn `COMPLETED`/`ASSIGNED`; không xóa đơn đã đăng; cập nhật nháp thay đúng dữ liệu con, giữ ảnh, xung đột `version`; lịch sử trạng thái; mã đơn unique (DB + retry); UTC và bộ lọc ngày giờ Việt Nam; upload sai định dạng (415), quá dung lượng (413), người khác xóa ảnh (404); object bị xóa khỏi MinIO; cache danh mục trong Redis và xóa cache; Flyway V3; các ràng buộc DB. Frontend: model form và tính tổng, wizard (kiểm tra từng bước, thêm/xóa điểm và hàng, lưu nháp, đăng đơn, sửa nháp, ánh xạ lỗi), danh sách (lọc, phân trang, lỗi, hủy), trang chi tiết, upload ảnh và lỗi.

Sprint 4 thêm: unit test Pricing Engine (từng thành phần, kết hợp, khung giờ qua đêm, làm tròn, giá tối thiểu, điều chỉnh âm, dữ liệu không hợp lệ) và provider Google (nhiều chặng, lỗi, timeout, không lộ key); integration test định giá (ví dụ 360.000, tổng khớp chi tiết, không có/hết hạn bảng giá, provider lỗi → ADMIN nhập quãng đường có audit, quyền truy cập, hết hạn, đã xác nhận không đổi, sửa đơn thay thế báo giá, đồng thời, đổi bảng giá không ảnh hưởng báo giá cũ, validation/trùng thời gian, cache); frontend (panel báo giá, form bảng giá, xử lý báo giá) và E2E luồng định giá. Hoàn thiện Sprint 4 thêm: provider Mapbox/OSRM/Google (thử lại chỉ lỗi tạm thời, quota), cache tuyến (hit/miss, thứ tự điểm, version, không cache lỗi, Redis lỗi, 6 request đồng thời → 1 lần gọi), phí dịch vụ theo điểm, integration test job hết hạn (3 luồng song song, không đụng trạng thái khác, API trả `EXPIRED`), dùng lại báo giá + 429/`Retry-After`, validation dịch vụ theo điểm, chặn chọn tài xế khi chưa có báo giá `ACCEPTED`; frontend: tách phí theo đơn/điểm, tự cập nhật khi hết hạn, đếm ngược rate limit, dịch vụ theo điểm trong form.

Sprint 5 thêm: unit test điều kiện xe (duyệt, đăng kiểm, hạng xe, xoay kiện, thể tích, đông lạnh/container) và bộ lọc Marketplace; integration test luồng đầy đủ, 6 lượt chọn đồng thời, các mã lỗi, quyền sở hữu/vai trò, rút/từ chối, hủy và hết hạn đóng yêu cầu, thông báo, admin, xóa cache; frontend (danh sách/chi tiết Marketplace, khung chọn tài xế, chuông thông báo) và E2E Marketplace. Hoàn thiện Sprint 5 thêm: đơn nhiều xe (từng slot, không vượt số xe, 4 lượt đồng thời cho xe cuối), trùng lịch tài xế (chọn đồng thời hai chuyến chồng lấn) và xe (exclusion constraint), loại thùng, xe chưa duyệt, gỡ/thay tài xế trước chuyến và chặn khi `IN_TRANSIT`, giao xong giải phóng lịch, job hết hạn ghi `SYSTEM`, thông báo realtime (SSE, phát lại theo `Last-Event-ID`, không trùng `event_key`), Redis Pub/Sub hai instance; frontend (tiến độ phân công, gỡ/thay, loại thùng, chuông realtime) và E2E đơn hai xe.

Hoàn thiện Sprint 3 thêm: unit test geocoding (Google thành công/không kết quả/lỗi/key bị từ chối, chỉ kết quả chính xác mới điền tọa độ, không ghi đè tọa độ người dùng, kết quả ngoài vùng bị loại, không có provider), job dọn mồ côi (giữ object mới/có metadata, dry-run, DB lỗi không xóa, ngưỡng an toàn, giới hạn mỗi lượt), backoff hàng đợi; integration test trên PostgreSQL + MinIO thật: hủy đơn xóa ảnh sau commit và giữ nguyên khi rollback, MinIO lỗi rồi thử lại tới khi xóa xong, DB lỗi sau upload không để lại object, MinIO lỗi khi upload trả 503, ảnh 4,9 MB qua stream, quyền truy cập, giới hạn 10 ảnh, quét mồ côi chỉ xóa object không ai tham chiếu, API geocoding khi chưa cấu hình; frontend ô tìm địa chỉ; E2E vòng đời ảnh.

Sprint 6 thêm: unit test chuyển trạng thái, điểm dừng, tọa độ, OTP (HMAC, khóa, hết hạn), trạng thái LIVE/STALE/OFFLINE/PAUSED/ENDED; integration test luồng ASSIGNED → COMPLETED với ảnh và GPS (PostgreSQL, Redis), giới hạn tần suất/trùng/nhảy vị trí/thời gian, quyền tài xế/khách/admin, OTP sai/khóa/gửi lại/hết hạn, điểm dừng theo thứ tự, mất Redis, sự cố có audit, luồng SSE chỉ của đúng đơn; frontend (danh sách/chi tiết chuyến, chia sẻ vị trí, theo dõi, OTP, sự cố) và E2E chuyến đi.

## Giới hạn còn tồn tại

**Sprint 9**

- MoMo/ZaloPay/hoàn tiền qua cổng và webhook SePay được viết theo tài liệu công khai của từng bên và có unit test chữ ký, nhưng chưa chạy thử với tài khoản sandbox thật trong môi trường phát triển này — cần thử end-to-end bằng sandbox trước khi bật production.
- Hóa đơn điện tử chỉ có bản giả lập; cần viết adapter cho nhà cung cấp đã ký hợp đồng. Hóa đơn không tự điều chỉnh khi hoàn tiền một phần (ADMIN hủy và khách xuất lại).
- Xe phụ của đơn nhiều xe đi thẳng lấy hàng → giao hàng; bỏ qua điểm, giao thất bại/hoàn hàng và đổi tài xế vẫn chỉ áp dụng cho xe dẫn đầu. ADMIN dùng "xác nhận thay" cho các trường hợp ngoại lệ của xe phụ.
- Vị trí xe phụ được làm mới bằng polling 20 giây (xe dẫn đầu vẫn dùng SSE).
- ETA theo tuyến đường dùng thời gian lái xe điển hình của nhà cung cấp, chưa tính tắc đường theo thời gian thực (trừ khi nhà cung cấp tự tính).

**Sprint 8**

- Chưa có app di động native: web không gửi GPS khi chạy nền/tắt màn hình, chưa có push notification.
- Email/SMS/VNPay cần tài khoản nhà cung cấp thật; mặc định dev ghi tin ra log và tắt VNPay. Chưa có MoMo/ZaloPay, hóa đơn điện tử.
- Hoàn tiền chỉ **ghi nhận** tiền đã trả lại ngoài hệ thống (không gọi API hoàn tiền của VNPay/ngân hàng).
- ETA là ước tính theo đường chim bay, không theo tuyến đường/giao thông thật.
- Đơn nhiều xe: bỏ qua điểm, giao thất bại, đổi tài xế áp dụng cho luồng chuyến của tài xế dẫn đầu (như Sprint 6).
- Dọn object mồ côi vẫn chỉ quét `shipments/`; giấy tờ, ảnh đại diện bị thay được xóa qua hàng đợi xóa, không qua sweeper.
- Thu hồi access token tức thì thêm một truy vấn nhỏ (có index) mỗi request.

**Hoàn thiện (main)**

- Điểm trung bình tính trực tiếp từ bảng `driver_ratings` mỗi lần hiển thị (có index theo tài xế); khi lượng dữ liệu lớn nên lưu tổng hợp vào `driver_profiles`.

**Sprint 7**

- Chuyển khoản ngân hàng vẫn do ADMIN đối chiếu sao kê thủ công (chưa đọc sao kê/webhook ngân hàng); VNPay đã có từ Sprint 8.
- Hoa hồng một tỉ lệ chung (theo biến môi trường), chưa theo loại xe/khu vực; đổi tỉ lệ chỉ áp dụng cho đơn hoàn thành sau đó.
- Đơn nhiều xe chia đều thu nhập giữa các tài xế, chưa theo loại xe/quãng đường từng xe.
- Chưa xuất hóa đơn VAT/chứng từ.

**Sprint 6**

- Kênh OTP mặc định vẫn là thông báo trong ứng dụng; đặt `TRIP_OTP_CHANNEL=sms` để gửi SMS cho người nhận (Sprint 8).
- Web không gửi GPS khi chạy nền/tắt màn hình; tracking nền cần app native.
- Kiểm tra vị trí ở mức hợp lý (thời gian, thứ tự, tốc độ nhảy) — không chống được thiết bị bị giả lập GPS chủ đích.
- Mỗi instance giữ luồng SSE trong bộ nhớ; scale ngang cần Redis (đã có Pub/Sub) và sticky không bắt buộc.


**Sprint 5**

- Đơn nhiều xe dùng **một luồng chuyến** (Sprint 6) do tài xế dẫn đầu thực hiện; các xe còn lại chưa có màn hình chuyến/GPS/OTP riêng.
- Lịch bận tính từ giờ lấy hàng tới hạn giao (hoặc thời lượng mặc định) + đệm; không tính thời gian di chuyển giữa hai chuyến theo bản đồ.
- Phân công cũ đã trùng lịch trước V9 không bị chặn (giữ nguyên dữ liệu); phân công mới luôn được kiểm tra.
- Thay tài xế một bước chỉ chọn trong các yêu cầu đang chờ; khi đơn đã đủ xe các yêu cầu khác đã bị từ chối, nên thường phải gỡ tài xế rồi chờ tài xế mới gửi yêu cầu.
- Luồng SSE giữ trong bộ nhớ từng instance (fan-out qua Redis Pub/Sub); chưa có push mobile/email.
- Danh sách cache tối đa 30s nên một đơn vừa qua hạn nhận có thể còn hiện tới 30s; gửi yêu cầu luôn kiểm tra lại nên không nhận nhầm.


**Sprint 4**

- Mapbox và OSRM cần tọa độ mọi điểm (Google dùng được địa chỉ). Quota đếm theo cửa sổ giờ/ngày cố định (UTC), không phải cửa sổ trượt; Redis lỗi thì quota chỉ đếm trong từng instance.
- Giới hạn tính giá đếm số phiên bản đã tạo; lần bấm trả lại báo giá cũ (dữ liệu không đổi) không bị tính.
- Đăng đơn chưa bắt buộc có báo giá đã xác nhận (giữ hành vi Sprint 3); chỉ đơn có báo giá `ACCEPTED` mới lên Marketplace, và chọn tài xế cũng kiểm tra lại báo giá `ACCEPTED`.
- Phí theo điểm dùng cùng mức phí dịch vụ với phí theo đơn (phạm vi chỉnh tại `/admin/services` từ Sprint 8).


**Sprint 3**

- Chưa tính giá cước, phụ phí dịch vụ, khoảng cách (Sprint 4); `estimated_price`/`final_price` luôn null.
- Chưa tích hợp bản đồ/geocoding; tọa độ do khách tự nhập hoặc để trống.
- Đơn đã đăng không sửa được (hết hạn tự động đã có từ Sprint 5).
- Dữ liệu số nhà ở Việt Nam trên OpenStreetMap còn thưa: nhiều địa chỉ chỉ tìm được tới mức đường/phường, khi đó tọa độ để trống (hoặc người dùng tự chọn gợi ý gần đúng). Server công cộng miễn phí chỉ dành cho lưu lượng nhỏ.
- Báo giá bằng OSRM cần đủ tọa độ mọi điểm; nếu tọa độ chưa được điền (vừa lưu xong, hoặc không tìm được) thì vẫn chờ quản trị viên nhập quãng đường như trước.
- Ảnh vẫn đi qua backend (stream, không presigned upload) để giữ nguyên kiểm tra quyền, magic bytes và metadata trước khi chấp nhận.
- Ảnh hàng hóa của đơn đã hủy bị xóa ngay; ảnh khiếu nại, ảnh chuyến được giữ.
- E2E chỉ chạy Chromium (đã chạy trong CI trên stack Compose dùng một lần).

**Sprint 2**

- Khi `ACCOUNT_REQUIRE_VERIFICATION=false` (mặc định), đăng ký vẫn trả 409 khi email/SĐT đã tồn tại (đã giới hạn theo IP); bật cờ này để ẩn hoàn toàn.
- Rate limit theo IP dựa trên `X-Forwarded-For` do nginx đặt (`$remote_addr`). Cổng 8080 của backend đang được publish trong Compose; nếu backend lộ trực tiếp ra ngoài, header này có thể bị giả mạo — production chỉ nên mở backend sau reverse proxy tin cậy. Giới hạn theo identifier không bị ảnh hưởng.
- Chưa có danh mục loại xe cấu hình được qua giao diện.
- Khóa JWT là HMAC đối xứng; nếu sau này có nhiều dịch vụ cần xác minh token, nên chuyển sang RS256/JWKS.
