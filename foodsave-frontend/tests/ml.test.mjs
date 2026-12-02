import test from "node:test";
import assert from "node:assert/strict";
import { buildSellThroughRequest, forecastAdvice, forecastHeadline, forecastSource, forecastTone, percent, pickReasonText } from "../src/ml.ts";
import { api } from "../src/api.ts";

const draft = {originalPrice: "2000", foodSavePrice: "900", quantity: "5", pickupStart: "2026-12-03T18:00", pickupEnd: "2026-12-03T21:00"};
const forecast = (overrides = {}) => ({
  probability: 0.55, currentDiscountPercent: 30, recommendedDiscountPercent: 50, recommendedPrice: 1000,
  recommendedProbability: 0.82, curve: [], factors: [], source: "PRIOR", trainingSamples: 4, ...overrides
});

test("запрос прогноза собирается только из полного и корректного черновика", () => {
  assert.deepEqual(buildSellThroughRequest(draft, "BAKERY"),
    {category: "BAKERY", originalPrice: 2000, foodSavePrice: 900, quantity: 5, pickupStart: draft.pickupStart, pickupEnd: draft.pickupEnd});
  assert.equal(buildSellThroughRequest({...draft, foodSavePrice: ""}, "BAKERY"), null);
  assert.equal(buildSellThroughRequest({...draft, foodSavePrice: "2000"}, "BAKERY"), null, "без скидки");
  assert.equal(buildSellThroughRequest({...draft, quantity: "1.5"}, "BAKERY"), null);
  assert.equal(buildSellThroughRequest({...draft, quantity: "0"}, "BAKERY"), null);
  assert.equal(buildSellThroughRequest({...draft, pickupEnd: "2026-12-03T17:00"}, "BAKERY"), null);
  assert.equal(buildSellThroughRequest({...draft, pickupStart: "не дата"}, "BAKERY"), null);
});

test("вероятность переводится в проценты и тон", () => {
  assert.equal(percent(0.834), 83);
  assert.equal(percent(1.2), 100);
  assert.equal(forecastTone(0.8), "high");
  assert.equal(forecastTone(0.5), "mid");
  assert.equal(forecastTone(0.2), "low");
  assert.equal(forecastHeadline(forecast({probability: 0.9})), "Высокий шанс распродать всё");
});

test("совет предлагает поднять, снизить или оставить скидку", () => {
  assert.match(forecastAdvice(forecast()), /^Скидка 50% \(1\s000 ₸\) поднимет шанс до 82%$/);
  assert.match(forecastAdvice(forecast({probability: 0.93, currentDiscountPercent: 70, recommendedDiscountPercent: 45})), /^Можно скидку поменьше: при 45%/);
  assert.equal(forecastAdvice(forecast({currentDiscountPercent: 50})), "Цена выглядит оптимальной для этого предложения");
  assert.equal(forecastSource({source: "TRAINED", trainingSamples: 120}), "Модель обучена на 120 завершённых предложениях");
  assert.match(forecastSource({source: "PRIOR", trainingSamples: 3}), /базовая модель/);
});

test("причины персональных рекомендаций", () => {
  const label = () => "Выпечка";
  const pick = (reason, reasonDetail = null) => ({listing: {}, score: 70, reason, reasonDetail});
  assert.equal(pickReasonText(pick("CATEGORY", "BAKERY"), label), "Ты часто берёшь: выпечка");
  assert.equal(pickReasonText(pick("SIMILAR", "Пекарня Нан"), label), "Берут те, кто заказывает в «Пекарня Нан»");
  assert.equal(pickReasonText(pick("REPEAT", "Кафе"), label), "Снова в «Кафе»");
  assert.equal(pickReasonText(pick("POPULAR", "Кафе"), label), "Популярно у покупателей");
  assert.equal(pickReasonText(pick("BEST_VALUE"), label), "Выгодно прямо сейчас");
});

test("ML endpoints", async () => {
  const prevFetch = globalThis.fetch, prevStorage = globalThis.localStorage;
  const calls = [];
  globalThis.localStorage = {getItem: () => "jwt"};
  globalThis.fetch = async (url, options = {}) => { calls.push(`${options.method ?? "GET"} ${url}`); return {ok: true, text: async () => "{}"}; };
  try {
    await api.ml.sellThrough(buildSellThroughRequest(draft, "BAKERY"));
    await api.ml.recommendations("ALMATY");
    await api.ml.model();
    await api.ml.retrain();
  } finally {
    globalThis.fetch = prevFetch; globalThis.localStorage = prevStorage;
  }
  assert.deepEqual(calls, [
    "POST http://localhost:8081/api/ml/sell-through",
    "GET http://localhost:8081/api/ml/recommendations?city=ALMATY&limit=4",
    "GET http://localhost:8081/api/ml/model",
    "POST http://localhost:8081/api/ml/model/retrain"
  ]);
});
