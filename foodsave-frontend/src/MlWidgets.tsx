import { useEffect, useState } from "react";
import { BrainCircuit, RefreshCw, Sparkles, TrendingDown, TrendingUp } from "lucide-react";
import { api } from "./api";
import { ListingCard } from "./components";
import { CATEGORY_THEME } from "./visuals";
import { forecastAdvice, forecastHeadline, forecastSource, forecastTone, percent, pickReasonText } from "./ml";
import type { City, Listing, MlModelStatus, PersonalPicks, SellThroughForecast, SellThroughRequest } from "./types";
import { dt, errText } from "./utils";
import "./ml.css";

/** Sell-through forecast inside the listing form; refreshes while the seller edits price and quantity. */
export function SellThroughPanel({request, onApplyPrice}: {request: SellThroughRequest | null; onApplyPrice: (price: number) => void}) {
  const [forecast, setForecast] = useState<SellThroughForecast | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const key = request ? JSON.stringify(request) : "";
  useEffect(() => {
    if (!key) { setForecast(null); setError(""); return; }
    let alive = true;
    const timer = window.setTimeout(async () => {
      setLoading(true);
      try {
        const next = await api.ml.sellThrough(JSON.parse(key) as SellThroughRequest);
        if (alive) { setForecast(next); setError(""); }
      } catch (e) {
        if (alive) setError(errText(e, "Прогноз временно недоступен"));
      } finally {
        if (alive) setLoading(false);
      }
    }, 500);
    return () => { alive = false; window.clearTimeout(timer); };
  }, [key]);

  if (!request) return <section className="span ml-panel ml-panel-idle"><BrainCircuit size={18}/><span>Заполни цены, количество и время выдачи — ML-модель оценит шанс распродать всё.</span></section>;
  if (error && !forecast) return <section className="span ml-panel ml-panel-idle"><BrainCircuit size={18}/><span>{error}</span></section>;
  if (!forecast) return <section className="span ml-panel ml-panel-idle" aria-busy="true"><RefreshCw size={18} className="spin"/><span>Считаем прогноз…</span></section>;

  const tone = forecastTone(forecast.probability);
  const canApply = Math.abs(forecast.recommendedDiscountPercent - forecast.currentDiscountPercent) > 2;
  const maxBar = forecast.curve.length;
  return <section className={`span ml-panel tone-${tone}`} aria-live="polite">
    <div className="ml-head">
      <span className="ml-badge"><BrainCircuit size={16}/> ML-прогноз продаж</span>
      {loading && <RefreshCw size={14} className="spin ml-loading"/>}
    </div>
    <div className="ml-body">
      <div className="ml-gauge" style={{"--p": percent(forecast.probability)} as React.CSSProperties}>
        <b>{percent(forecast.probability)}%</b><small>шанс распродать</small>
      </div>
      <div className="ml-text">
        <strong>{forecastHeadline(forecast)}</strong>
        <p>{forecastAdvice(forecast)}</p>
        {canApply && <button type="button" className="ghost-btn small" onClick={() => onApplyPrice(forecast.recommendedPrice)}><Sparkles size={14}/> Применить скидку {forecast.recommendedDiscountPercent}%</button>}
      </div>
      <div className="ml-curve" role="img" aria-label="Шанс распродать в зависимости от скидки">
        {forecast.curve.map((point, i) => <i key={point.discountPercent} title={`${point.discountPercent}% → ${percent(point.probability)}%`}
          className={point.discountPercent === forecast.recommendedDiscountPercent ? "pick" : Math.abs(point.discountPercent - forecast.currentDiscountPercent) < 3 ? "now" : ""}
          style={{height: `${Math.max(6, point.probability * 100)}%`, animationDelay: `${(i / maxBar) * 0.4}s`}}/>)}
        <span>скидка 10% → 90%</span>
      </div>
    </div>
    {!!forecast.factors.length && <div className="ml-factors">{forecast.factors.map(f => <span key={f.label} className={f.impact >= 0 ? "up" : "down"}>
      {f.impact >= 0 ? <TrendingUp size={13}/> : <TrendingDown size={13}/>}{f.label}</span>)}</div>}
    <small className="ml-source">{forecastSource(forecast)}</small>
  </section>;
}

/** "Picked for you" row in the catalogue. Hidden when the model has no signal yet. */
export function PersonalPicksRow({city, refreshKey, onOpen}: {city: City; refreshKey: string; onOpen: (listing: Listing) => void}) {
  const [picks, setPicks] = useState<PersonalPicks | null>(null);
  useEffect(() => {
    let alive = true;
    api.ml.recommendations(city, 4).then(next => { if (alive) setPicks(next); }).catch(() => { if (alive) setPicks(null); });
    return () => { alive = false; };
  }, [city, refreshKey]);
  if (!picks || !picks.items.length) return null;
  return <section className="ml-picks" data-reveal>
    <div className="ml-picks-head">
      <span className="recommendation-icon"><BrainCircuit size={19}/></span>
      <div><b>{picks.personalized ? "Подобрано для тебя" : "Популярно у покупателей"}</b>
        <small>{picks.personalized ? "ML учитывает твои заказы и выбор похожих покупателей" : "Сделай первый заказ — и подборка станет персональной"}</small></div>
    </div>
    <div className="listing-grid ml-picks-grid">{picks.items.map((pick, index) => <ListingCard key={pick.listing.id} index={index} listing={pick.listing}
      recommendationReason={pickReasonText(pick, category => CATEGORY_THEME[category]?.label ?? category)} onOpen={() => onOpen(pick.listing)}/>)}</div>
  </section>;
}

/** Admin overview: what the sell-through model has learned and how well it generalises. */
export function MlModelCard() {
  const [status, setStatus] = useState<MlModelStatus | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => { api.ml.model().then(setStatus).catch(e => setError(errText(e, "Не удалось загрузить модель"))); }, []);
  const retrain = async () => {
    setBusy(true);
    try { setStatus(await api.ml.retrain()); setError(""); }
    catch (e) { setError(errText(e, "Не удалось переобучить модель")); }
    finally { setBusy(false); }
  };
  const top = status?.weights.slice(0, 5) ?? [];
  const max = Math.max(0.001, ...top.map(w => w.impact));
  return <div className="admin-card ml-model-card" data-reveal>
    <div className="admin-card-head">
      <div><h3>ML-модель продаж</h3><p className="muted">Логистическая регрессия: шанс, что предложение распродадут</p></div>
      <button className="ghost-btn small" onClick={() => void retrain()} disabled={busy}><RefreshCw size={14} className={busy ? "spin" : ""}/> Переобучить</button>
    </div>
    {error && <p className="admin-error" role="alert">{error}</p>}
    {status && <>
      <div className="ml-model-stats">
        <div><b>{status.source === "TRAINED" ? "Обучена" : "Базовая"}</b><small>{status.source === "TRAINED" ? `вес данных ${percent(status.learnedWeight)}%` : "мало истории"}</small></div>
        <div><b>{status.samples}</b><small>завершённых предложений</small></div>
        <div><b>{status.cvAuc != null ? status.cvAuc.toFixed(2) : "—"}</b><small>ROC AUC (5-fold CV)</small></div>
        <div><b>{status.cvAccuracy != null ? `${percent(status.cvAccuracy)}%` : "—"}</b><small>точность</small></div>
      </div>
      <div className="ml-weights">{top.map(w => <div key={w.label}><span>{w.label}</span><i><em style={{width: `${(w.impact / max) * 100}%`}}/></i></div>)}</div>
      <small className="muted">{status.trainedAt ? `Обучена ${dt(status.trainedAt)} · ` : ""}переобучается каждые 30 минут; нужно ≥ 30 завершённых предложений с обоими исходами</small>
    </>}
  </div>;
}
