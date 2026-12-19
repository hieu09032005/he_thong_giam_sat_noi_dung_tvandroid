export function origin(raw: string, dev: boolean) {
  const value = raw.trim().replace(/\/+$/, "");
  if (
    !/^https?:\/\/[a-zA-Z0-9.-]+(:\d{1,5})?$/.test(value) ||
    (!dev && !value.startsWith("https://"))
  )
    return null;
  return value;
}
export function validate(email: string, password: string, name?: string) {
  if (
    email.length > 254 ||
    !/^\S+@[^@\s]+\.[^@\s]+$/.test(email) ||
    email.split("@").length !== 2
  )
    return "Kiểm tra lại địa chỉ email.";
  if (
    !password ||
    password.includes("\0") ||
    new TextEncoder().encode(password).length > 72
  )
    return "Mật khẩu phải có từ 1 đến 72 byte UTF-8.";
  if (name !== undefined) {
    if (!name.trim() || name.length > 100)
      return "Tên hiển thị cần từ 1 đến 100 ký tự.";
    if (!password.trim() || Array.from(password).length < 8)
      return "Mật khẩu cần ít nhất 8 ký tự.";
  }
}
export const validLimit = (s: string) =>
  /^\d{1,4}$/.test(s) && Number(s) >= 1 && Number(s) <= 1440;
export function localDay(offset = 0) {
  const d = new Date();
  d.setDate(d.getDate() + offset);
  return [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, "0"),
    String(d.getDate()).padStart(2, "0"),
  ].join("-");
}
export function validDates(from: string, to: string) {
  const valid = (s: string) =>
    /^\d{4}-\d\d-\d\d$/.test(s) &&
    Number.isFinite(Date.parse(s)) &&
    new Date(s).toISOString().startsWith(s);
  return (
    valid(from) &&
    valid(to) &&
    from <= to &&
    Date.parse(to) - Date.parse(from) <= 30 * 86400000
  );
}
export const when = (s?: string | null) =>
  s ? new Date(s).toLocaleString("vi-VN") : "Chưa có dữ liệu";
export function duration(ms: number) {
  if (ms > 0 && ms < 1000) return "< 1 giây";
  const s = Math.floor(ms / 1000);
  return [
    s >= 3600 ? Math.floor(s / 3600) + " giờ" : "",
    s >= 60 ? Math.floor((s % 3600) / 60) + " phút" : "",
    (s % 60) + " giây",
  ]
    .filter(Boolean)
    .join(" ");
}
export function errorText(status?: number) {
  return (
    (
      {
        400: "Dữ liệu không hợp lệ. Hãy kiểm tra các trường.",
        401: "Email hoặc mật khẩu không đúng.",
        403: "Bạn không có quyền thực hiện thao tác này.",
        404: "Dữ liệu không còn tồn tại. Hãy tải lại danh sách.",
        409: "Dữ liệu đã thay đổi hoặc đã tồn tại.",
        422: "Không thể áp dụng dữ liệu này.",
        429: "Quá nhiều yêu cầu. Vui lòng thử lại sau.",
        500: "Máy chủ gặp lỗi.",
        503: "Dịch vụ tạm thời không khả dụng.",
      } as Record<number, string>
    )[status ?? 0] ??
    "Không thể kết nối máy chủ. Kiểm tra mạng và địa chỉ Backend."
  );
}
export const policyConflict = (status?: number) => status === 409;
export const expired = (end: number, now = Date.now()) =>
  !Number.isFinite(end) || end <= now;
export const policyNotice =
  "Đã lưu thay đổi trên máy chủ. TV sẽ cập nhật trong lần đồng bộ thành công tiếp theo.";
