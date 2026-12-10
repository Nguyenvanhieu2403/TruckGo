# Deploy TruckGo miễn phí

| Thành phần | Dịch vụ (gói free) | Giới hạn cần biết |
|---|---|---|
| Frontend Angular | Cloudflare Pages | Pages Functions: 100.000 request/ngày |
| Backend Spring Boot | Render Web Service (Docker, Free) | 512 MB RAM, ngủ sau 15 phút không có request, khởi động lại mất khoảng 1 phút |
| PostgreSQL | Neon (Free) | 0,5 GB dữ liệu |
| Redis | Render Key Value (Free) | 25 MB, mất dữ liệu khi khởi động lại (chỉ dùng làm cache, rate limit) |
| Lưu ảnh, giấy tờ | Cloudflare R2 | 10 GB miễn phí |

Vì sao dùng Render Key Value thay vì Upstash: Upstash bắt buộc TLS, còn cấu hình Redis của TruckGo chỉ có `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`. Key Value của Render nối qua mạng nội bộ, không cần TLS.

Làm theo đúng thứ tự dưới đây.

## Bước 0. Đưa code lên GitHub
1. Chép file `frontend/functions/api/[[path]].js` (kèm theo hướng dẫn này) vào repo, đúng đường dẫn đó.
2. Kiểm tra `.gitignore` đã loại `.env`, `node_modules`, `target`, `dist`. Không push file `.env` thật.
3. Xóa 2 file rác `javac.*.args` (ở gốc và trong `backend/`) nếu không cần.
4. Push lên một repo GitHub (để Private cũng được).

## Bước 1. Database: Neon
1. Đăng ký https://neon.tech, tạo project, chọn region Singapore (`aws-ap-southeast-1`).
2. Tạo database `truckgo`.
3. Vào **Connect**, lấy host, user, password. Ghi lại theo dạng JDBC:
   `jdbc:postgresql://<host>/truckgo?sslmode=require`
   (dùng host **không** có `-pooler` để migration chạy ổn định).

## Bước 2. Lưu file: Cloudflare R2
1. Cloudflare Dashboard > **R2** > Create bucket, ví dụ `truckgo-private`. Để Private.
2. R2 > **Manage API tokens** > Create token, quyền *Object Read & Write*, chỉ cho bucket này.
3. Ghi lại Access Key ID, Secret Access Key và Account ID.

## Bước 3. Redis: Render Key Value
1. Đăng ký https://render.com (đăng nhập bằng GitHub).
2. **New > Key Value**, gói Free, region Singapore.
3. Ghi lại **Internal** host và port (thường là 6379).

## Bước 4. Backend: Render Web Service
1. **New > Web Service** > chọn repo > Language **Docker**.
2. Root Directory: `backend`. Dockerfile Path: `./Dockerfile`. Region: Singapore. Instance: **Free**.
3. Health Check Path: `/actuator/health` (nếu deploy báo health fail thì đổi sang `/api/v1/health`).
4. Thêm biến môi trường:

```
APP_ENV=prod
PORT=8080
SERVER_PORT=8080
JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=65 -XX:+UseSerialGC -XX:MaxMetaspaceSize=160m -Xss512k -XX:TieredStopAtLevel=1

# Neon (biến SPRING_* ghi đè cấu hình trong application.yml, để thêm được sslmode=require)
SPRING_DATASOURCE_URL=jdbc:postgresql://<neon-host>/truckgo?sslmode=require
SPRING_DATASOURCE_USERNAME=<neon-user>
SPRING_DATASOURCE_PASSWORD=<neon-password>
POSTGRES_HOST=<neon-host>
POSTGRES_PORT=5432
POSTGRES_DB=truckgo
POSTGRES_USER=<neon-user>
POSTGRES_PASSWORD=<neon-password>

# Render Key Value
REDIS_HOST=<internal-host>
REDIS_PORT=6379
REDIS_PASSWORD=

# Đăng nhập (tạo khóa bằng: openssl rand -base64 48)
JWT_SECRET=<khoa-base64>
REFRESH_COOKIE_SECURE=true
REFRESH_COOKIE_SAMESITE=Strict
CORS_ALLOWED_ORIGINS=https://<ten-project>.pages.dev

# Cloudflare R2
STORAGE_PROVIDER=s3
S3_ENDPOINT=https://<account-id>.r2.cloudflarestorage.com
S3_REGION=auto
S3_PATH_STYLE=true
S3_BUCKET=truckgo-private
S3_ACCESS_KEY=<r2-access-key>
S3_SECRET_KEY=<r2-secret>
S3_KEY_PREFIX=truckgo/prod
S3_CREATE_BUCKET=false

# Các dịch vụ trả phí: tắt hoặc để chế độ thử
ONLINE_PAYMENT_PROVIDER=none
EINVOICE_PROVIDER=simulated
MAPS_ROUTE_PROVIDER=osrm
MAPS_GEOCODING_PROVIDER=photon
ACCOUNT_REQUIRE_VERIFICATION=false
EMAIL_PROVIDER=log
SMS_PROVIDER=log
```

5. Deploy, đợi log báo Spring Boot đã chạy. Ghi lại URL, ví dụ `https://truckgo-api.onrender.com`.
6. Thử mở `https://truckgo-api.onrender.com/api/v1/health`.

Lưu ý:
- Nếu khởi động bị lỗi vì `APP_ENV=prod` không cho dùng `EMAIL_PROVIDER=log` hoặc `SMS_PROVIDER=log`, đổi sang `none` (hoặc dùng gói free của Resend để gửi e-mail thật).
- Nếu log báo hết RAM (OOMKilled), giảm `MaxRAMPercentage` xuống 60.
- Tạo admin đầu tiên: làm theo mục "first admin" trong README, đặt tạm `ADMIN_BOOTSTRAP_EMAIL`, `ADMIN_BOOTSTRAP_PASSWORD`, `ADMIN_BOOTSTRAP_FULL_NAME`, sau khi tạo xong thì xóa 3 biến này.

## Bước 5. Frontend: Cloudflare Pages
1. Cloudflare > **Workers & Pages** > Create > **Pages** > Connect to Git > chọn repo.
2. Cấu hình build:
   - Framework preset: `None`
   - Root directory: `frontend`
   - Build command: `npm ci && npm run build`
   - Build output directory: `dist/truckgo/browser`
3. Biến môi trường (Production):
   - `NODE_VERSION=24`
   - `BACKEND_URL=https://truckgo-api.onrender.com`
4. Save and Deploy. Mở `https://<ten-project>.pages.dev`.
5. Nếu tên project Pages khác với giá trị trong `CORS_ALLOWED_ORIGINS`, quay lại Render sửa cho khớp.

## Bước 6. Kiểm tra
- Đăng ký, đăng nhập, tải lại trang mà vẫn còn đăng nhập (cookie refresh hoạt động).
- Tải ảnh lên (R2 hoạt động).
- Thông báo realtime hiện ra (luồng SSE đi qua Pages Function).

## Về giới hạn gói free
- Render ngủ sau 15 phút không dùng, lần mở đầu tiên sẽ chờ khoảng 1 phút. Có thể dùng UptimeRobot (free) ping `/api/v1/health` mỗi 10 phút để giữ thức, nhưng 750 giờ/tháng của Render chỉ đủ cho một service chạy liên tục.
- Các job chạy nền (hết hạn báo giá, dọn session) chỉ chạy khi backend đang thức.
- Gói này hợp để demo hoặc thử nghiệm. Khi có người dùng thật nên chuyển backend sang một VPS nhỏ và dùng `docker-compose.yml` sẵn có.
