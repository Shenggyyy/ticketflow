import { adminZh, adminEn } from './admin-i18n.ts';
import { apiZh, apiEn } from './api-i18n.ts';
export type Language = 'zh-CN' | 'en';
export const languageStorageKey = 'ticketflow.language';
export const locales: Record<Language, string> = { 'zh-CN': 'zh-CN', en: 'en-GB' };

export const zh = {
  ...adminZh,
  ...apiZh,
  assistant: '购票助手', assistantHint: '说说你想看什么，或让我推荐一张票。推荐不会占座，点击「确认购买」后才会下单并模拟支付。',
  assistantHelp: '你能干什么', assistantSuggest: '随便来一张',
  assistantExample: '例如，周六晚上星河，两张连座，合计 300 元以内', assistantInput: '购票需求', assistantSend: '发送',
  assistantPending: '正在处理请求…', assistantError: '暂时无法获取助手回复。可继续手动选座。', assistantSteps: '执行步骤',
  assistantStep: '正在执行「{label}」…',
  assistantSearch: '查询场次', assistantOptions: '筛选座位', assistantHold: '预留座位', assistantCheck: '查看预留', assistantRelease: '释放座位',
  assistantConfirm: '确认购买', assistantCancel: '放弃', assistantOption: '方案 {number}', assistantChoose: '预留第 {number} 个方案', assistantHoldCard: '预留此方案',
  assistantCheckout: '正在核对预留、下单并模拟支付…', assistantReleasing: '正在释放座位…', assistantReleased: '已放弃预留，座位已释放。',
  browseAction: '发现活动', searchEvents: '搜索当前活动', searchPlaceholder: '活动名称、场馆或类别', allCategories: '全部活动', backToEvents: '返回活动列表', noMatches: '没有匹配的活动', noMatchesHint: '试试其他名称，或清除筛选。', clearFilters: '清除筛选',
  firstSession: '演出时间', priceFrom: '{amount} 起', pricePending: '选择场次查看价格', datePending: '选择活动查看场次', previewHint: '所示场次最低票面价，库存以选座页为准。',
  saleOpen: '售票中', saleSoon: '即将开售', saleClosed: '售票结束', localTime: '场馆当地时间', utcTime: '协调世界时', salesPeriod: '售票时间', seatCount: '已选 {count} 座',
  selectionSummary: '选座摘要', selectionHint: '选择座位后，登录并持座以继续。', heldSeats: '已持有的座位', seatReference: '座位 #{id}', removeSeat: '移除 {seat}', total: '合计', priceEstimate: '选座金额预估，持座后由服务端确认。',
  bookingSteps: '购票步骤', stepSeats: '选座', stepOrder: '订单', stepPayment: '模拟支付', stepTickets: '我的票', timeLeft: '剩余时间', deadline: '截止时间', simulationHint: '仅模拟支付，不会扣款。', bookingExpired: '持座已到期，请刷新状态或重新选座。',
  seatGuide: '每次最多 4 座。可横向滑动座位图，或使用方向键移动焦点。', heldLegend: '已持有', soldLegend: '已售', zoomIn: '放大座位图', zoomOut: '缩小座位图', resetMap: '重置视图', mapControls: '座位图工具',
  sessionDetails: '选择场次', ticketSeat: '座位', ticketVenue: '场馆', ticketDate: '演出时间', ticketPrice: '票面金额', orderDeadline: '付款截止', orderSeats: '{count} 个座位', accountHint: '一个账户，管理你的订单与票。',
  pageTitle: 'TicketFlow · 找到你的座位', language: '界面语言', navigation: '主导航', explore: '浏览活动', orders: '我的订单', tickets: '我的票', signIn: '登录', categoryMusic: '音乐',
  categoryFestival: '音乐节', categoryDance: '舞蹈', categoryTheatre: '话剧', categoryFamily: '亲子', categoryComedy: '喜剧',
  demo: 'V1 演示 · 合成活动 · 模拟支付', demoEventName: '合成演示之夜', demoEventDescription: '本地合成演示活动，不代表真实活动，也不涉及真实资金。', dismissError: '关闭错误提示', requestId: '请求 ID：{id}', retryAfter: '请在 {seconds} 秒后重试。',
  accountEyebrow: '你的 TICKETFLOW 账户', welcome: '欢迎，{name}', registerHeading: '为下一次相聚留个座位。', loginHeading: '很高兴再次见到你。',
  signedIn: '你已登录。可通过上方导航查看订单和票。', signOut: '退出登录', displayName: '显示名称', email: '邮箱', password: '密码', wait: '请稍候…',
  createAccount: '注册账户', toLogin: '已有账户？登录', toRegister: '还没有账户？注册', passwordHint: '注册密码需为 12–128 个字符。',
  starlightName: '星河 · 周末交响音乐会', starlightDescription: '弦乐与钢琴交织，听见夜空的第一颗星。',
  seaBreezeName: '海风 · 城市民谣夜', seaBreezeDescription: '一把木吉他，一场关于远方的音乐旅行。',
  heroEyebrow: '现场演出', heroTitle: '美好的夜晚，\n从合适的座位开始。', heroDescription: '挑一场喜欢的演出，在座位图上为你和朋友选座。',
  booking: '当前预订', bookingEyebrow: '你的预订 · 场次 {id}', orderTitle: '订单 {id}', holdTitle: '持座 {id}',
  countdown: '持座倒计时', countdownHint: '倒计时仅供参考。资格由服务端裁决，下单不会延长持座期限。', createOrder: '创建订单',
  simulateSuccess: '模拟成功', simulateFailure: '模拟失败', cancelBooking: '取消预订', refreshOrder: '刷新订单状态', viewTickets: '查看我的票',
  exploreHeading: '浏览活动', eventsShown: '显示 {count} 个活动', loadingEvents: '正在加载活动…', noEvents: '暂无已发布活动。',
  noEventsHint: '管理员可通过文档中的 API 演示创建并发布合成活动。', chooseSession: '选择场次 →', salesWindow: '售票：{start} — {end}', noSessions: '暂无公开场次。',
  chooseSeats: '选择 1–4 个座位', refreshSeats: '刷新座位', available: '可选', selected: '已选', heldSold: '持有 / 已售',
  stage: '舞台', seatMap: '座位图', noSeats: '暂无座位。', retryHold: '重试持座请求', holdSeats: '持有所选座位', signInHold: '登录后持座',
  yourTicketflow: '你的 TICKETFLOW', signInBookings: '登录后查看你的预订。', loadingBookings: '正在加载你的预订…', noOrders: '暂无订单，先选择一个活动吧。',
  orderEyebrow: '订单 {id} · 场次 {sessionId}', continueBooking: '继续预订', viewBooking: '查看预订', noTickets: '暂无票。模拟支付成功后即可查看。',
  ticketEyebrow: '{status} · 票 {id}', showTicket: '显示票', ticketCredential: '票凭证', closeTicket: '关闭票', ownerCredential: '仅限本人查看的凭证',
  credentialHint: '此二维码包含票凭证；本演示未提供核销或防重放服务。', qrAlt: '票凭证二维码', footer: 'TicketFlow · V1 演示', footerHint: '权威库存 · 服务端定价 · 仅模拟支付',
  holdNotice: '所选座位已全部持有，服务端期限保持不变。', orderNotice: '订单已按服务端价格创建，持座期限不会延长。',
  paidNotice: '模拟支付成功，你的票已准备好。', failedNotice: '模拟支付失败，可在原期限内重试。', cancelledNotice: '未付款的持座和订单已一并取消。', signedOutNotice: '已退出登录。',
  statusAvailable: '可选', statusHeld: '已持有', statusSold: '已售', statusActive: '持座中', statusConverted: '已结算', statusCancelled: '已取消', statusExpired: '已到期',
  statusPending: '待支付', statusPaid: '已支付', statusIssued: '已出票', statusUnknown: '状态未知', roleUser: '普通用户', roleAdmin: '管理员',
  errorGeneric: '请求未能完成，请稍后重试。', errorNetwork: '未收到响应，结果尚未确认。重试会复用原请求标识。',
  errorInvalidInput: '请检查输入信息后重试。', errorCredentials: '邮箱或密码不正确，或账户当前不可用。', errorUnauthenticated: '请登录后继续。', errorToken: '登录已失效，请重新登录。',
  errorForbidden: '当前请求未获授权，请检查登录状态或重新登录。', errorOrigin: '当前访问来源未获授权。', errorNotFound: '资源不存在或当前不可见。',
  errorEmailExists: '此邮箱已注册，请登录或换一个邮箱。', errorSeat: '部分座位已不可选，请刷新后重新选择。', errorNotOnSale: '当前不在该场次的售票时间内。',
  errorHoldInactive: '持座已失效，请重新选择座位。', errorHoldExpired: '持座已到期，请重新选择座位。', errorHoldSettled: '该预订已结算，无法取消。',
  errorInventory: '持座库存已发生变化，请刷新预订状态。', errorOrderInactive: '订单当前无法支付，请刷新订单状态。', errorOrderExpired: '订单已到期，无法继续支付。',
  errorKeyReused: '请求标识与原操作不一致，请先查看预订状态。', errorTicketInactive: '票凭证当前不可用。', errorRate: '请求过于频繁，请稍后重试。',
  errorDatabase: '数据库暂不可用，请稍后使用同一请求标识重试。', errorMethod: '此操作暂不支持，请刷新页面后重试。', errorMedia: '请求格式不受支持，请刷新页面后重试。',
  errorFrozen: '已发布的布局或价格不可修改。', errorLayoutLimit: '场馆布局已达到数量上限。', errorSectionExists: '分区名称已存在。', errorSeatExists: '座位编号或位置已存在。',
  errorSessionLimit: '活动场次数量已达到上限。', errorState: '当前状态不允许执行此操作。', errorSalesEnded: '售票已结束。', errorPricing: '部分分区尚未配置价格。',
  errorLayout: '布局不完整或超出座位数量限制。', errorPriceLimit: '价格档数量已达到上限。', errorPriceExists: '价格档名称或分区映射已存在。',
  validationRequired: '请填写此字段。', validationEmail: '请输入有效邮箱。', validationPassword: '注册密码需为 12–128 个字符。', validationName: '显示名称最多 80 个字符。',
};
export type TranslationKey = keyof typeof zh;
export const en: Record<TranslationKey, string> = {
  ...adminEn,
  ...apiEn,
  assistant: 'Booking assistant', assistantHint: 'Tell me what you’d like to see or ask for a suggestion. Suggestions don’t hold seats. Only Confirm purchase creates an order and simulates payment.',
  assistantHelp: 'What can you do?', assistantSuggest: 'Suggest one ticket',
  assistantExample: 'Try two seats together for Starlight on Saturday evening, up to CNY 300 total', assistantInput: 'Booking request', assistantSend: 'Send',
  assistantPending: 'Working on your request…', assistantError: 'The assistant is unavailable. You can still pick seats manually.', assistantSteps: 'Steps',
  assistantStep: 'In progress · {label}',
  assistantSearch: 'Find sessions', assistantOptions: 'Check seats', assistantHold: 'Hold seats', assistantCheck: 'Check hold', assistantRelease: 'Release seats',
  assistantConfirm: 'Confirm purchase', assistantCancel: 'Release hold', assistantOption: 'Option {number}', assistantChoose: 'Hold option {number}', assistantHoldCard: 'Hold this option',
  assistantCheckout: 'Checking the hold, placing your order and simulating payment…', assistantReleasing: 'Releasing seats…', assistantReleased: 'Hold cancelled. Your seats have been released.',
  browseAction: 'Discover events', searchEvents: 'Search shown events', searchPlaceholder: 'Event, venue or category', allCategories: 'All events', backToEvents: 'Back to events', noMatches: 'No matching events', noMatchesHint: 'Try another name or clear the filters.', clearFilters: 'Clear filters',
  firstSession: 'Showtime', priceFrom: 'From {amount}', pricePending: 'Choose a session for prices', datePending: 'Choose an event for dates', previewHint: 'Lowest face value for the session shown. Check the seat map for availability.',
  saleOpen: 'On sale', saleSoon: 'Coming soon', saleClosed: 'Sales closed', localTime: 'Venue local time', utcTime: 'UTC', salesPeriod: 'Sales', seatCount: '{count} selected',
  selectionSummary: 'Seat selection', selectionHint: 'Select your seats, then sign in and hold them to continue.', heldSeats: 'Held seats', seatReference: 'Seat #{id}', removeSeat: 'Remove {seat}', total: 'Total', priceEstimate: 'Selection estimate. The server confirms prices when seats are held.',
  bookingSteps: 'Booking steps', stepSeats: 'Seats', stepOrder: 'Order', stepPayment: 'Simulated payment', stepTickets: 'My tickets', timeLeft: 'Time remaining', deadline: 'Deadline', simulationHint: 'Simulated payment only. No money is charged.', bookingExpired: 'The hold has expired. Refresh its status or select seats again.',
  seatGuide: 'Up to 4 seats per booking. Swipe the map horizontally or use arrow keys to move focus.', heldLegend: 'Held', soldLegend: 'Sold', zoomIn: 'Zoom in on seat map', zoomOut: 'Zoom out of seat map', resetMap: 'Reset view', mapControls: 'Seat map controls',
  sessionDetails: 'Choose a session', ticketSeat: 'Seat', ticketVenue: 'Venue', ticketDate: 'Event time', ticketPrice: 'Face value', orderDeadline: 'Payment deadline', orderSeats: '{count} seats', accountHint: 'One account for your orders and tickets.',
  pageTitle: 'TicketFlow · Find your seat', language: 'Interface language', navigation: 'Main navigation', explore: 'Explore', orders: 'My orders', tickets: 'My tickets', signIn: 'Sign in', categoryMusic: 'Music',
  categoryFestival: 'Festival', categoryDance: 'Dance', categoryTheatre: 'Theatre', categoryFamily: 'Family', categoryComedy: 'Comedy',
  demo: 'V1 demo · Synthetic events · Simulated payments', demoEventName: 'Synthetic Demo Night', demoEventDescription: 'Local synthetic fixture. No real event or funds.', dismissError: 'Dismiss error', requestId: 'Request ID: {id}', retryAfter: 'Retry after {seconds} seconds.',
  accountEyebrow: 'YOUR TICKETFLOW ACCOUNT', welcome: 'Welcome, {name}', registerHeading: 'Make room for your next night out.', loginHeading: 'Good to see you.',
  signedIn: 'You are signed in. Your orders and tickets are available from the navigation above.', signOut: 'Sign out', displayName: 'Display name', email: 'Email', password: 'Password', wait: 'Please wait…',
  createAccount: 'Create account', toLogin: 'Already registered? Sign in', toRegister: 'New here? Create an account', passwordHint: 'Registration passwords need 12–128 characters.',
  starlightName: 'Starlight · Weekend Symphony', starlightDescription: 'Strings and piano meet under the first star of the evening.',
  seaBreezeName: 'Sea Breeze · Urban Folk Night', seaBreezeDescription: 'An acoustic journey through songs of distant places.',
  heroEyebrow: 'LIVE EVENTS', heroTitle: 'A great night starts with the right seat.', heroDescription: 'Find a show you love and pick seats together on the map.',
  booking: 'Current booking', bookingEyebrow: 'YOUR BOOKING · SESSION {id}', orderTitle: 'Order {id}', holdTitle: 'Hold {id}',
  countdown: 'Hold countdown', countdownHint: 'Countdown is a hint. The server decides eligibility; creating an order never extends the deadline.', createOrder: 'Create order',
  simulateSuccess: 'Simulate success', simulateFailure: 'Simulate failure', cancelBooking: 'Cancel booking', refreshOrder: 'Refresh order status', viewTickets: 'View my tickets',
  exploreHeading: 'Explore events', eventsShown: '{count} events shown', loadingEvents: 'Loading events…', noEvents: 'No published events yet.',
  noEventsHint: 'An administrator can create and publish synthetic events using the documented API demo.', chooseSession: 'Choose a session →', salesWindow: 'Sales {start} — {end}', noSessions: 'No published sessions yet.',
  chooseSeats: 'Choose 1–4 seats', refreshSeats: 'Refresh seats', available: 'Available', selected: 'Selected', heldSold: 'Held / sold',
  stage: 'STAGE', seatMap: 'Seat map', noSeats: 'No seats available to display.', retryHold: 'Retry hold request', holdSeats: 'Hold selected seats', signInHold: 'Sign in to hold seats',
  yourTicketflow: 'YOUR TICKETFLOW', signInBookings: 'Sign in to see your bookings.', loadingBookings: 'Loading your bookings…', noOrders: 'No orders yet. Find an event to get started.',
  orderEyebrow: 'ORDER {id} · SESSION {sessionId}', continueBooking: 'Continue booking', viewBooking: 'View booking', noTickets: 'No tickets yet. Tickets appear after a successful simulated payment.',
  ticketEyebrow: '{status} · TICKET {id}', showTicket: 'Show ticket', ticketCredential: 'Ticket credential', closeTicket: 'Close ticket', ownerCredential: 'OWNER-ONLY CREDENTIAL',
  credentialHint: 'This QR carries a credential. It is not a redemption or replay-prevention service.', qrAlt: 'Ticket credential QR', footer: 'TicketFlow · V1 demonstration', footerHint: 'Authoritative inventory. Server prices. Simulated payment only.',
  holdNotice: 'All selected seats are held. The server deadline is unchanged.', orderNotice: 'Order created from server prices. This does not extend the hold.',
  paidNotice: 'Simulated payment succeeded. Your tickets are ready.', failedNotice: 'Simulated payment failed. You may retry before the original deadline.', cancelledNotice: 'The unpaid hold and order were cancelled together.', signedOutNotice: 'Signed out.',
  statusAvailable: 'Available', statusHeld: 'Held', statusSold: 'Sold', statusActive: 'Held', statusConverted: 'Settled', statusCancelled: 'Cancelled', statusExpired: 'Expired',
  statusPending: 'Pending payment', statusPaid: 'Paid', statusIssued: 'Issued', statusUnknown: 'Unknown status', roleUser: 'User', roleAdmin: 'Administrator',
  errorGeneric: 'Request could not be completed. Please retry later.', errorNetwork: 'The response was not received and the outcome is unconfirmed. Retry to reuse the same request key.',
  errorInvalidInput: 'Check your input and try again.', errorCredentials: 'The email or password is incorrect, or the account is unavailable.', errorUnauthenticated: 'Sign in to continue.', errorToken: 'Your session has expired. Please sign in again.',
  errorForbidden: 'This request is not authorized. Check your session or sign in again.', errorOrigin: 'This access origin is not authorized.', errorNotFound: 'The resource does not exist or is not visible to you.',
  errorEmailExists: 'This email is already registered. Sign in or use another email.', errorSeat: 'Some seats are unavailable. Refresh and select your group again.', errorNotOnSale: 'This session is outside its sale window.',
  errorHoldInactive: 'The hold is inactive. Select seats again.', errorHoldExpired: 'The hold has expired. Select seats again.', errorHoldSettled: 'This booking is settled and cannot be cancelled.',
  errorInventory: 'Held inventory has changed. Refresh your booking status.', errorOrderInactive: 'This order cannot be paid now. Refresh its status.', errorOrderExpired: 'The order has expired and cannot be paid.',
  errorKeyReused: 'The request key does not match its original operation. Check your booking status first.', errorTicketInactive: 'The ticket credential is unavailable.', errorRate: 'Too many requests. Please retry later.',
  errorDatabase: 'The database is temporarily unavailable. Retry later using the same request key.', errorMethod: 'This operation is unsupported. Reload and try again.', errorMedia: 'The request format is unsupported. Reload and try again.',
  errorFrozen: 'Published layouts or prices cannot be changed.', errorLayoutLimit: 'The venue layout limit has been reached.', errorSectionExists: 'The section name already exists.', errorSeatExists: 'The seat number or position already exists.',
  errorSessionLimit: 'The event session limit has been reached.', errorState: 'This operation is not allowed in the current state.', errorSalesEnded: 'Sales have ended.', errorPricing: 'Some sections still need prices.',
  errorLayout: 'The layout is incomplete or exceeds the seat limit.', errorPriceLimit: 'The price tier limit has been reached.', errorPriceExists: 'The price name or section mapping already exists.',
  validationRequired: 'Fill in this field.', validationEmail: 'Enter a valid email address.', validationPassword: 'Registration passwords need 12–128 characters.', validationName: 'Display names have at most 80 characters.',
};
export type Translator = (key: TranslationKey, values?: Record<string, string | number>) => string;
export function translator(language: Language): Translator {
  const messages = language === 'en' ? en : zh;
  return (key, values = {}) => messages[key].replace(/\{(\w+)\}/g, (match, name: string) => Object.hasOwn(values, name) ? String(values[name]) : match);
}
export function readLanguage(storage?: Pick<Storage, 'getItem'>): Language {
  try { return (storage ?? globalThis.localStorage).getItem(languageStorageKey) === 'en' ? 'en' : 'zh-CN'; } catch { return 'zh-CN'; }
}
export function saveLanguage(language: Language, storage?: Pick<Storage, 'setItem'>) {
  try { (storage ?? globalThis.localStorage).setItem(languageStorageKey, language); } catch { /* Preferences are optional when storage is blocked. */ }
}
const statuses: Record<string, TranslationKey> = { DRAFT: 'statusDraft', PUBLISHED: 'statusPublished', CLOSED: 'statusClosed', AVAILABLE: 'statusAvailable', HELD: 'statusHeld', SOLD: 'statusSold', ACTIVE: 'statusActive', CONVERTED: 'statusConverted', CANCELLED: 'statusCancelled', EXPIRED: 'statusExpired', PENDING_PAYMENT: 'statusPending', PAID: 'statusPaid', ISSUED: 'statusIssued' };
export function statusText(t: Translator, status: string) { return t(Object.hasOwn(statuses, status) ? statuses[status] : 'statusUnknown'); }
/** Local display label for a recognized category; free-form business categories stay verbatim. */
const categories: Record<string, TranslationKey> = {
  MUSIC: 'categoryMusic', FESTIVAL: 'categoryFestival', DANCE: 'categoryDance',
  THEATRE: 'categoryTheatre', FAMILY: 'categoryFamily', COMEDY: 'categoryComedy',
};
export function categoryText(t: Translator, category: string) {
  return Object.hasOwn(categories, category) ? t(categories[category]) : category;
}
export const errorKeys: Record<string, TranslationKey> = {
  INVALID_INPUT: 'errorInvalidInput', INVALID_CREDENTIALS: 'errorCredentials', UNAUTHENTICATED: 'errorUnauthenticated', INVALID_TOKEN: 'errorToken', FORBIDDEN: 'errorForbidden', FORBIDDEN_ORIGIN: 'errorOrigin', NOT_FOUND: 'errorNotFound',
  EMAIL_EXISTS: 'errorEmailExists', SEAT_UNAVAILABLE: 'errorSeat', NOT_ON_SALE: 'errorNotOnSale', HOLD_INACTIVE: 'errorHoldInactive', HOLD_EXPIRED: 'errorHoldExpired', HOLD_SETTLED: 'errorHoldSettled', HOLD_INVENTORY_CHANGED: 'errorInventory',
  ORDER_INACTIVE: 'errorOrderInactive', ORDER_EXPIRED: 'errorOrderExpired', IDEMPOTENCY_KEY_REUSED: 'errorKeyReused', TICKET_INACTIVE: 'errorTicketInactive', RATE_LIMITED: 'errorRate', DATABASE_UNAVAILABLE: 'errorDatabase',
  METHOD_NOT_ALLOWED: 'errorMethod', UNSUPPORTED_MEDIA_TYPE: 'errorMedia', INTERNAL_ERROR: 'errorGeneric', NETWORK_UNCONFIRMED: 'errorNetwork',
  LAYOUT_FROZEN: 'errorFrozen', SESSION_FROZEN: 'errorFrozen', LAYOUT_LIMIT: 'errorLayoutLimit', SECTION_EXISTS: 'errorSectionExists', SEAT_EXISTS: 'errorSeatExists', SESSION_LIMIT: 'errorSessionLimit', INVALID_STATE: 'errorState',
  SALES_ENDED: 'errorSalesEnded', INCOMPLETE_PRICING: 'errorPricing', INVALID_LAYOUT: 'errorLayout', PRICE_LIMIT: 'errorPriceLimit', PRICE_EXISTS: 'errorPriceExists',
  FORM_DRAFT: 'validationDraft', FORM_REQUIRED: 'validationRequired', FORM_EMAIL: 'validationEmail', FORM_PASSWORD: 'validationPassword', FORM_NAME: 'validationName',
};
export type ErrorInfo = { code: string; requestId?: string; retryAfter?: number };
export function errorText(t: Translator, error: ErrorInfo): string {
  // Never render a backend message, unknown code, or an unsanitized correlation value.
  const parts = [t(Object.hasOwn(errorKeys, error.code) ? errorKeys[error.code] : 'errorGeneric')];
  if (error.code === 'RATE_LIMITED' && error.retryAfter !== undefined) parts.push(t('retryAfter', { seconds: error.retryAfter }));
  if (error.requestId && /^[A-Za-z0-9_-]{1,64}$/.test(error.requestId)) parts.push(t('requestId', { id: error.requestId }));
  return parts.join(' · ');
}
