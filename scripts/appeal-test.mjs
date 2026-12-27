// 用户侧申诉闭环接口测试。
// 需要先初始化一个独立测试库并启动后端；可通过 API_BASE 指向隔离环境，默认 http://127.0.0.1:8080/api。
// 每次运行都会创建独立用户、商品和举报，会写入业务数据，请勿指向正式数据。
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';

const base = (process.env.API_BASE || 'http://127.0.0.1:8080/api').replace(/\/+$/, '');
let passed = 0;

async function request(method, path, { token, body } = {}) {
  const headers = { Accept: 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  let response;
  try {
    response = await fetch(base + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(15_000)
    });
  } catch (error) {
    throw new Error(`${method} ${path} 请求失败：${error.cause?.code || error.message}。请确认后端和 API_BASE 指向隔离测试环境。`);
  }
  const payload = await response.json().catch(() => null);
  return { status: response.status, body: payload };
}

async function ok(method, path, options = {}) {
  const result = await request(method, path, options);
  if (result.status < 200 || result.status >= 300 || result.body?.code !== 0) {
    throw new Error(`${method} ${path} 期望成功，实际 HTTP ${result.status}：${JSON.stringify(result.body)}`);
  }
  return result.body.data;
}

function pass(message) {
  passed += 1;
  console.log(`通过 ${passed}  ${message}`);
}

let studentSeq = 0;
async function login(username, password) {
  return ok('POST', '/auth/login', { body: { username, password } });
}

async function verifiedUser(tag) {
  const run = randomBytes(3).toString('hex');
  const username = `ap${tag}${run}`;
  const password = 'AppealTest123';
  const registered = await ok('POST', '/auth/register', {
    body: { username, password, nickname: `申诉测试${tag}${run}`, college: '计算机学院' }
  });
  const studentNo = `${String(Date.now()).slice(-9)}${String(studentSeq++).padStart(3, '0')}`;
  await ok('POST', '/users/me/campus-auth', {
    token: registered.token,
    body: { studentNo, realName: '申诉测试', college: '计算机学院' }
  });
  return { id: registered.user.id, token: registered.token, username };
}

async function againstMe(token) {
  return ok('GET', '/reports/against-me?page=1&size=50', { token });
}

async function notifications(token) {
  return ok('GET', '/notifications?page=1&size=50', { token });
}

async function main() {
  const admin = await login('admin', 'admin123');
  const reporter = await verifiedUser('r');
  const target = await verifiedUser('t');
  const other = await verifiedUser('o');

  const unauthenticated = await request('GET', '/reports/against-me');
  assert.equal(unauthenticated.status, 401, '未登录不能查看除自己外的处置');
  pass('新增“我的处置”查询必须登录');

  /* -------------------- 一、用户举报：限权 → 申诉 → 撤销原处置 -------------------- */
  const reportA = await ok('POST', '/reports', {
    token: reporter.token,
    body: {
      targetType: 'USER',
      targetId: target.id,
      category: 'FRAUD',
      description: '申诉闭环测试：该用户存在交易欺诈行为，请平台核实并处理。'
    }
  });
  const handledA = await ok('POST', `/admin/reports/${reportA.id}/handle`, {
    token: admin.token,
    body: {
      result: 'UPHELD',
      ruleBasis: '测试规则 BR-TEST-01',
      reason: '申诉闭环测试：认定举报成立并限制账户权限',
      actionType: 'LIMIT',
      durationDays: 3
    }
  });
  const originalHandling = handledA.handlingResult;
  assert.equal(handledA.status, 'UPHELD');
  assert.equal(handledA.actionSummary, '限制账户权限');
  assert.equal((await ok('GET', '/auth/me', { token: target.token })).accountStatus, 'LIMITED');
  pass('举报成立并执行限权，被处置方账户进入 LIMITED');

  const listA = await againstMe(target.token);
  const recordA = listA.records.find((row) => row.id === reportA.id);
  assert.ok(recordA, '被处置方应能在“我的申诉”中看到针对自己的成立处置');
  assert.equal(recordA.appealEligible, true);
  assert.equal(recordA.status, 'UPHELD');
  assert.equal(recordA.actionSummary, '限制账户权限');
  assert.equal(recordA.handlingResult, originalHandling);
  assert.equal(recordA.appealReason ?? null, null);
  for (const forbidden of ['description', 'reporterId', 'reporterNickname', 'snapshot', 'handlerName', 'targetId']) {
    assert.equal(Object.hasOwn(recordA, forbidden), false, `被处置方视图不应返回 ${forbidden}`);
  }
  assert.equal((await againstMe(other.token)).records.some((row) => row.id === reportA.id), false, '无关用户不能看到他人的处置记录');
  assert.equal((await request('GET', `/reports/${reportA.id}`, { token: target.token })).status, 403, '被处置方仍不能通过管理员举报详情读取举报原文');
  pass('“我的申诉”只展示被处置方所需字段，不泄露举报人、举报原文和快照；无关用户不可见');

  const sanctionNotice = (await notifications(target.token)).records.find(
    (notice) => notice.title.includes('账户处置通知') && notice.relatedId === reportA.id
  );
  assert.ok(sanctionNotice, '处置通知应带申诉入口关联信息');
  assert.equal(sanctionNotice.relatedType, 'APPEAL');
  pass('账户处置通知携带 APPEAL/reportId，可跳转到“我的申诉”');

  const appealedA = await ok('POST', `/reports/${reportA.id}/appeal`, {
    token: target.token,
    body: { reason: '申诉闭环测试：交易并未欺诈，请复核原认定。' }
  });
  assert.equal(appealedA.status, 'PENDING_APPEAL');
  assert.equal(appealedA.handlingResult, originalHandling, '提交申诉不能覆盖原处理结论');
  assert.ok(appealedA.appealAt);
  assert.equal(appealedA.appealOutcome ?? null, null);
  const afterAppeal = await againstMe(target.token);
  const recordPending = afterAppeal.records.find((row) => row.id === reportA.id);
  assert.equal(recordPending.status, 'PENDING_APPEAL');
  assert.equal(recordPending.appealEligible, false);
  assert.equal(recordPending.appealReason, '申诉闭环测试：交易并未欺诈，请复核原认定。');

  const duplicate = await request('POST', `/reports/${reportA.id}/appeal`, {
    token: target.token,
    body: { reason: '重复提交申诉的测试理由不应生效' }
  });
  assert.equal(duplicate.status, 409, '同一处置不能重复提交申诉');
  pass('被处置方可提交一次申诉，状态进入 PENDING_APPEAL 且不可重复提交');

  const missingUphold = await request('POST', `/admin/reports/${reportA.id}/appeal/resolve`, {
    token: admin.token,
    body: { reason: '故意漏传复核结论，应该被参数校验拒绝' }
  });
  assert.equal(missingUphold.status, 400, '复核请求必须显式给出是否维持原结论');
  assert.equal((await againstMe(target.token)).records.find((row) => row.id === reportA.id).status, 'PENDING_APPEAL', '无效请求不能改变申诉状态');
  pass('复核请求漏传 uphold 被参数校验拒绝，状态保持不变');

  const reviewReasonA = '申诉闭环测试：复核认为原证据不足，撤销原处置。';
  const resolvedA = await ok('POST', `/admin/reports/${reportA.id}/appeal/resolve`, {
    token: admin.token,
    body: { uphold: false, reason: reviewReasonA }
  });
  assert.equal(resolvedA.status, 'REJECTED');
  assert.equal(resolvedA.appealOutcome, 'REVOKED');
  assert.equal(resolvedA.appealOutcomeText, '撤销原处理结论');
  assert.equal(resolvedA.appealReviewReason, reviewReasonA);
  assert.ok(resolvedA.appealResolvedAt);
  assert.equal(resolvedA.handlingResult, originalHandling, '申诉复核说明应单独保存，不能覆盖原处理结论');
  const meAfterRevoke = await ok('GET', '/auth/me', { token: target.token });
  assert.equal(meAfterRevoke.accountStatus, 'NORMAL');
  assert.ok(!meAfterRevoke.limitedUntil, '撤销限权后应清除限权到期时间');
  pass('申诉撤销限权后账户恢复 NORMAL，原处理结论不被复核说明覆盖');

  const actionsA = await ok('GET', `/admin/users/${target.id}/actions`, { token: admin.token });
  const reversedActionA = actionsA.find((action) => action.actionType === 'LIMIT' && action.reversalReason === reviewReasonA);
  assert.ok(reversedActionA, '管理端应能查询到对应处置被撤销');
  assert.ok(reversedActionA.reversedAt);
  pass('撤销结论写回对应处置记录（reversedAt / reversalReason），而非整段删除历史');

  const resolvedListA = await againstMe(target.token);
  const recordRevoked = resolvedListA.records.find((row) => row.id === reportA.id);
  assert.equal(recordRevoked.status, 'REJECTED');
  assert.equal(recordRevoked.appealOutcome, 'REVOKED');
  assert.equal(recordRevoked.appealEligible, false);
  assert.equal(recordRevoked.handlingResult, originalHandling);
  assert.ok(recordRevoked.appealResolvedAt);
  const outcomeNotice = (await notifications(target.token)).records.find(
    (notice) => notice.title === '申诉复核结果' && notice.relatedId === reportA.id
  );
  assert.ok(outcomeNotice, '被处置方应收到申诉复核结果通知');
  assert.equal(outcomeNotice.relatedType, 'APPEAL');
  assert.ok(outcomeNotice.content.includes('撤销原处理结论'));
  const reporterDetail = await ok('GET', `/reports/${reportA.id}`, { token: reporter.token });
  assert.equal(reporterDetail.appealOutcome, 'REVOKED');
  assert.equal(reporterDetail.appealReviewReason, reviewReasonA);
  assert.equal(reporterDetail.handlingResult, originalHandling);
  assert.equal((await request('POST', `/admin/reports/${reportA.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: true, reason: '重复复核应失败' }
  })).status, 409);
  pass('复核结果在双方视图与通知中可见，已复核的申诉不能被再次复核');

  /* -------------------- 二、用户举报：维持原结论 + 一次性申诉限制 -------------------- */
  const reportB = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: target.id, category: 'SPAM', description: '申诉闭环测试：该用户疑似发布广告刷屏，请核实。' }
  });
  const handledB = await ok('POST', `/admin/reports/${reportB.id}/handle`, {
    token: admin.token,
    body: { result: 'UPHELD', ruleBasis: '测试规则 BR-TEST-02', reason: '申诉闭环测试：举报成立，予以警告', actionType: 'WARN', durationDays: null }
  });
  const originalHandlingB = handledB.handlingResult;
  const recordB = (await againstMe(target.token)).records.find((row) => row.id === reportB.id);
  assert.equal(recordB.appealEligible, true);
  await ok('POST', `/reports/${reportB.id}/appeal`, {
    token: target.token, body: { reason: '申诉闭环测试：请复核该警告，认为并不存在刷屏行为。' }
  });
  const reviewReasonB = '申诉闭环测试：复核认为原处置适当，维持警告。';
  const resolvedB = await ok('POST', `/admin/reports/${reportB.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: true, reason: reviewReasonB }
  });
  assert.equal(resolvedB.status, 'UPHELD');
  assert.equal(resolvedB.appealOutcome, 'MAINTAINED');
  assert.equal(resolvedB.handlingResult, originalHandlingB);
  assert.equal((await ok('GET', '/auth/me', { token: target.token })).accountStatus, 'NORMAL');
  const recordBMaintained = (await againstMe(target.token)).records.find((row) => row.id === reportB.id);
  assert.equal(recordBMaintained.appealEligible, false);
  assert.equal(recordBMaintained.appealOutcome, 'MAINTAINED');
  assert.equal((await request('POST', `/reports/${reportB.id}/appeal`, {
    token: target.token, body: { reason: '再次申诉应被拒绝的测试理由' }
  })).status, 409);
  pass('维持原结论后同一举报不能再次申诉，原处理结论保持完整');

  const paged1 = await ok('GET', '/reports/against-me?page=1&size=1', { token: target.token });
  const paged2 = await ok('GET', '/reports/against-me?page=2&size=1', { token: target.token });
  assert.equal(paged1.total, 2);
  assert.equal(paged1.records.length, 1);
  assert.equal(paged2.records.length, 1);
  assert.notEqual(paged1.records[0].id, paged2.records[0].id);
  pass('“我的申诉”分页按服务端总数和分页参数返回');

  /* -------------------- 三、商品举报：违规下架 → 申诉 → 解除违规状态 -------------------- */
  const seller = await verifiedUser('s');
  const suffix = randomBytes(2).toString('hex');
  const draft = await ok('POST', '/items', {
    token: seller.token,
    body: {
      title: `申诉测试教材${suffix}`,
      categoryId: 1,
      condition: 'GOOD',
      description: '申诉闭环测试：用于验证违规下架经申诉撤销后的商品流转。',
      price: 18.5,
      handoverArea: '图书馆',
      images: ['/images/item-1.svg']
    }
  });
  await ok('POST', `/items/${draft.id}/submit`, { token: seller.token });
  await ok('POST', `/admin/items/${draft.id}/approve`, { token: admin.token });
  const itemReport = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'ITEM', targetId: draft.id, category: 'FAKE', description: '申诉闭环测试：该商品描述不实，申请管理员核实处理。' }
  });
  const handledItem = await ok('POST', `/admin/reports/${itemReport.id}/handle`, {
    token: admin.token,
    body: { result: 'UPHELD', ruleBasis: '测试规则 BR-TEST-03', reason: '申诉闭环测试：举报成立，违规下架商品', actionType: 'TAKEDOWN' }
  });
  assert.equal(handledItem.actionSummary.includes('违规下架商品'), true);
  assert.equal((await ok('GET', `/items/${draft.id}`, { token: seller.token })).status, 'VIOLATED');
  const takedownNotice = (await notifications(seller.token)).records.find(
    (notice) => notice.title === '商品被违规下架' && notice.relatedId === itemReport.id
  );
  assert.ok(takedownNotice, '商品下架通知应关联申诉入口');
  assert.equal(takedownNotice.relatedType, 'APPEAL');
  const sellerRecord = (await againstMe(seller.token)).records.find((row) => row.id === itemReport.id);
  assert.equal(sellerRecord.appealEligible, true);
  assert.equal(sellerRecord.targetType, 'ITEM');
  assert.equal((await againstMe(other.token)).records.some((row) => row.id === itemReport.id), false);
  pass('商品卖家可在“我的申诉”看到自己商品的违规下架记录，下架通知指向申诉入口');

  await ok('POST', `/reports/${itemReport.id}/appeal`, {
    token: seller.token, body: { reason: '申诉闭环测试：商品描述真实，没有虚假信息，请重新核查。' }
  });
  const itemReviewReason = '申诉闭环测试：核查后认为描述不实证据不足，撤销违规下架。';
  const resolvedItem = await ok('POST', `/admin/reports/${itemReport.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: false, reason: itemReviewReason }
  });
  assert.equal(resolvedItem.appealOutcome, 'REVOKED');
  assert.equal(resolvedItem.handlingResult, handledItem.handlingResult);
  const afterRevokeItem = await ok('GET', `/items/${draft.id}`, { token: seller.token });
  assert.equal(afterRevokeItem.status, 'OFF_SHELF', '撤销违规下架后商品进入已下架状态，需重新提交审核');
  pass('申诉撤销商品违规下架后，商品由 VIOLATED 变为 OFF_SHELF，解除违规标记');

  const resubmitted = await ok('POST', `/items/${draft.id}/submit`, { token: seller.token });
  assert.equal(resubmitted.status, 'PENDING');
  const reapproved = await ok('POST', `/admin/items/${draft.id}/approve`, { token: admin.token });
  assert.equal(reapproved.status, 'ON_SALE');
  pass('撤销后可重新编辑并提交审核，审核通过后恢复上架');

  /* -------------------- 四、多项生效处置：撤销一项不能误解除另一项 -------------------- */
  const targetMulti = await verifiedUser('m');
  const reportM1 = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: targetMulti.id, category: 'ABUSE', description: '申诉闭环测试：多重处置校验，举报一。' }
  });
  const reportM2 = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: targetMulti.id, category: 'OTHER', description: '申诉闭环测试：多重处置校验，举报二。' }
  });
  for (const [reportId, days] of [[reportM1.id, 2], [reportM2.id, 5]]) {
    await ok('POST', `/admin/reports/${reportId}/handle`, {
      token: admin.token,
      body: { result: 'UPHELD', ruleBasis: '测试规则 BR-TEST-04', reason: '申诉闭环测试：两项限权同时存在', actionType: 'LIMIT', durationDays: days }
    });
  }
  assert.equal((await ok('GET', '/auth/me', { token: targetMulti.token })).accountStatus, 'LIMITED');
  for (const reportId of [reportM1.id, reportM2.id]) {
    await ok('POST', `/reports/${reportId}/appeal`, {
      token: targetMulti.token, body: { reason: '申诉闭环测试：申请复核这项限权处置。' }
    });
  }
  await ok('POST', `/admin/reports/${reportM1.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: false, reason: '申诉闭环测试：撤销第一项限权，但第二项仍应生效。' }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetMulti.token })).accountStatus, 'LIMITED');
  pass('撤销一项限权时，如仍有其他生效限权则不会误恢复为 NORMAL');

  await ok('POST', `/admin/reports/${reportM2.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: false, reason: '申诉闭环测试：撤销第二项限权后无其他生效处置。' }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetMulti.token })).accountStatus, 'NORMAL');
  pass('最后一项生效限权被撤销后，账户恢复 NORMAL');

  /* -------------------- 五、手动解封必须结清旧限制，后续举报封禁仍可申诉恢复 -------------------- */
  const targetReban = await verifiedUser('u');
  const reportReban1 = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: targetReban.id, category: 'FRAUD', description: '申诉回归测试：第一次举报成立并封禁。' }
  });
  await ok('POST', `/admin/reports/${reportReban1.id}/handle`, {
    token: admin.token,
    body: {
      result: 'UPHELD',
      ruleBasis: '测试规则 BR-TEST-05',
      reason: '申诉回归测试：举报成立并封禁账户',
      actionType: 'BAN',
      durationDays: null
    }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetReban.token })).accountStatus, 'BANNED');

  const manualUnbanReason = '申诉回归测试：管理员核实后手动解封';
  await ok('POST', `/admin/users/${targetReban.id}/sanction`, {
    token: admin.token,
    body: { actionType: 'UNBAN', reason: manualUnbanReason, ruleBasis: '测试规则 BR-TEST-05' }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetReban.token })).accountStatus, 'NORMAL');
  const actionsAfterUnban = await ok('GET', `/admin/users/${targetReban.id}/actions`, { token: admin.token });
  const reversedReportBan = actionsAfterUnban.find(
    (action) => action.actionType === 'BAN' && action.reversalReason === `管理员解封：${manualUnbanReason}`
  );
  assert.ok(reversedReportBan, '手动解封应把此前仍生效的 BAN 记录标记为已撤销');
  assert.ok(reversedReportBan.reversedAt);
  assert.equal(reversedReportBan.reversedBy, admin.user.id);
  pass('管理员手动解封后，此前生效的 BAN 记录同步标记为已撤销');

  const reportReban2 = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: targetReban.id, category: 'ABUSE', description: '申诉回归测试：解封后再次被举报并封禁。' }
  });
  await ok('POST', `/admin/reports/${reportReban2.id}/handle`, {
    token: admin.token,
    body: {
      result: 'UPHELD',
      ruleBasis: '测试规则 BR-TEST-05',
      reason: '申诉回归测试：解封后再次成立并封禁账户',
      actionType: 'BAN',
      durationDays: null
    }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetReban.token })).accountStatus, 'BANNED');
  await ok('POST', `/reports/${reportReban2.id}/appeal`, {
    token: targetReban.token, body: { reason: '申诉回归测试：申请复核解封后的新封禁。' }
  });
  await ok('POST', `/admin/reports/${reportReban2.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: false, reason: '申诉回归测试：撤销新封禁，旧封禁已在手动解封时结清。' }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetReban.token })).accountStatus, 'NORMAL');
  pass('手动解封结清新旧限制后，新的举报封禁经申诉撤销可恢复 NORMAL，不再被旧 BAN 阻挡');

  /* -------------------- 六、按剩余生效限制重算账户状态 -------------------- */
  const targetMixed = await verifiedUser('l');
  await ok('POST', `/admin/users/${targetMixed.id}/sanction`, {
    token: admin.token,
    body: { actionType: 'LIMIT', reason: '申诉回归测试：独立限权仍然生效', ruleBasis: '测试规则 BR-TEST-06', durationDays: 5 }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetMixed.token })).accountStatus, 'LIMITED');
  const reportMixed = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: targetMixed.id, category: 'OTHER', description: '申诉回归测试：在限权期间再次举报成立并封禁。' }
  });
  await ok('POST', `/admin/reports/${reportMixed.id}/handle`, {
    token: admin.token,
    body: {
      result: 'UPHELD', ruleBasis: '测试规则 BR-TEST-06', reason: '申诉回归测试：举报成立并封禁',
      actionType: 'BAN', durationDays: null
    }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetMixed.token })).accountStatus, 'BANNED');
  await ok('POST', `/reports/${reportMixed.id}/appeal`, {
    token: targetMixed.token, body: { reason: '申诉回归测试：对举报对应的封禁申请复核。' }
  });
  await ok('POST', `/admin/reports/${reportMixed.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: false, reason: '申诉回归测试：撤销举报对应的封禁，独立限权仍生效。' }
  });
  const mixedAfterRevoke = await ok('GET', '/auth/me', { token: targetMixed.token });
  assert.equal(mixedAfterRevoke.accountStatus, 'LIMITED');
  assert.ok(mixedAfterRevoke.limitedUntil, '重算为 LIMITED 后仍应保留剩余限权的到期时间');
  assert.equal(mixedAfterRevoke.statusReason, '申诉回归测试：独立限权仍然生效');
  pass('撤销封禁后如果仍有独立限权，账户应降为 LIMITED 并保留限权到期时间');

  const mixedUnbanReason = '申诉回归测试：结清剩余限权';
  await ok('POST', `/admin/users/${targetMixed.id}/sanction`, {
    token: admin.token, body: { actionType: 'UNBAN', reason: mixedUnbanReason }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetMixed.token })).accountStatus, 'NORMAL');
  const mixedActions = await ok('GET', `/admin/users/${targetMixed.id}/actions`, { token: admin.token });
  assert.ok(mixedActions.some(
    (action) => action.actionType === 'LIMIT'
      && action.reversalReason === `管理员解封：${mixedUnbanReason}`
      && action.reversedAt
  ));
  pass('手动解封结清剩余的 LIMIT 记录并恢复 NORMAL');

  const targetKeepBan = await verifiedUser('b');
  await ok('POST', `/admin/users/${targetKeepBan.id}/sanction`, {
    token: admin.token,
    body: { actionType: 'BAN', reason: '申诉回归测试：独立封禁仍然生效', ruleBasis: '测试规则 BR-TEST-07' }
  });
  const reportKeepBan = await ok('POST', '/reports', {
    token: reporter.token,
    body: { targetType: 'USER', targetId: targetKeepBan.id, category: 'FRAUD', description: '申诉回归测试：已有独立封禁时再次举报成立。' }
  });
  await ok('POST', `/admin/reports/${reportKeepBan.id}/handle`, {
    token: admin.token,
    body: { result: 'UPHELD', ruleBasis: '测试规则 BR-TEST-07', reason: '申诉回归测试：再次封禁', actionType: 'BAN', durationDays: null }
  });
  await ok('POST', `/reports/${reportKeepBan.id}/appeal`, {
    token: targetKeepBan.token, body: { reason: '申诉回归测试：申请复核举报对应的封禁。' }
  });
  const keepBanReviewReason = '申诉回归测试：撤销举报对应的封禁，但保留独立封禁。';
  await ok('POST', `/admin/reports/${reportKeepBan.id}/appeal/resolve`, {
    token: admin.token, body: { uphold: false, reason: keepBanReviewReason }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetKeepBan.token })).accountStatus, 'BANNED');
  pass('另一条独立 BAN 仍生效时，撤销举报对应的封禁不会误解除账户封禁');

  const keepBanUnbanReason = '申诉回归测试：最终解封并结清所有限制';
  await ok('POST', `/admin/users/${targetKeepBan.id}/sanction`, {
    token: admin.token, body: { actionType: 'UNBAN', reason: keepBanUnbanReason }
  });
  assert.equal((await ok('GET', '/auth/me', { token: targetKeepBan.token })).accountStatus, 'NORMAL');
  const keepBanActions = await ok('GET', `/admin/users/${targetKeepBan.id}/actions`, { token: admin.token });
  const bansAfterUnban = keepBanActions.filter((action) => action.actionType === 'BAN');
  assert.equal(bansAfterUnban.length, 2);
  assert.ok(bansAfterUnban.every((action) => action.reversedAt), '手动解封应结清所有仍未撤销的 BAN 记录');
  assert.ok(bansAfterUnban.some(
    (action) => action.reversalReason === `管理员解封：${keepBanUnbanReason}`
  ));
  pass('手动解封结清剩余的 BAN 记录并恢复 NORMAL');

  console.log(`\n用户侧申诉闭环测试全部通过：${passed} 项`);
}

main().catch((error) => {
  console.error('\n测试失败：', error.message);
  process.exitCode = 1;
});
