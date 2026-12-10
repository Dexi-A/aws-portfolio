import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { createRoot } from "react-dom/client";
import "./styles.css";

const categories = [
  ["main", "主菜"],
  ["side", "副菜"],
  ["rice", "ごはん"],
  ["soup", "スープ"],
] as const;

type Search = { q: string; category: string; page: number };
type Recipe = { id: string; title: string; category: string; minutes: number; hasImage: boolean };
type Page = { items: Recipe[]; page: number; pageSize: number; total: number };
type Detail = { recipe: Recipe; ingredients: string[]; steps: string[] };

function categoryLabel(id: string) {
  return categories.find(([key]) => key === id)?.[1] ?? id;
}

function readRoute() {
  const [path, query = ""] = (window.location.hash.slice(1) || "/").split("?", 2);
  const params = new URLSearchParams(query);
  return {
    id: /^\/recipes\/([a-z0-9-]{1,48})$/.exec(path)?.[1],
    search: {
      q: params.get("q") ?? "",
      category: params.get("category") ?? "",
      page: Number(params.get("page") ?? "1"),
    },
  };
}

function searchParams(search: Search) {
  const params = new URLSearchParams();
  if (search.q) params.set("q", search.q);
  if (search.category) params.set("category", search.category);
  if (search.page !== 1) params.set("page", String(search.page));
  return params.toString();
}

function routeFor(search: Search, id?: string) {
  const query = searchParams(search);
  const path = id ? "#/recipes/" + id : "#/";
  return query ? path + "?" + query : path;
}

function useApi<T>(path: string) {
  const [result, setResult] = useState<{ data?: T; error?: number }>({});
  useEffect(() => {
    const request = new AbortController();
    fetch(path, { signal: request.signal }).then(async (response) => {
      if (response.ok) {
        const data = (await response.json()) as T;
        if (!request.signal.aborted) setResult({ data });
      } else if (!request.signal.aborted) {
        setResult({ error: response.status });
      }
    }).catch(() => {
      if (!request.signal.aborted) setResult({ error: 503 });
    });
    return () => request.abort();
  }, [path]);
  return result;
}

function RequestStatus({ error }: { error?: number }) {
  if (error === undefined) return <p className="message" role="status">読み込み中…</p>;
  const message = error === 404 ? "レシピが見つかりません。"
    : error === 400 ? "検索条件を確認してください。"
    : "データを取得できませんでした。時間をおいて再読み込みしてください。";
  return <p className="message" role="alert">{message}</p>;
}

function RecipeImage({ recipe }: { recipe: Recipe }) {
  const [failed, setFailed] = useState(false);
  if (!recipe.hasImage || failed) return null;
  return <img className="recipe-image" src={"/api/recipes/" + recipe.id + "/image"}
    alt={recipe.title} onError={() => setFailed(true)} />;
}

function Results({ search }: { search: Search }) {
  const { data, error } = useApi<Page>("/api/recipes?" + searchParams(search));

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    window.location.hash = routeFor({
      q: String(values.get("q") ?? "").trim(),
      category: String(values.get("category") ?? ""),
      page: 1,
    });
  }

  return <>
    <section className="intro">
      <h1>今日、何つくる？</h1>
      <p>料理名やカテゴリから、食卓の一品を探す。</p>
    </section>
    <form className="search" onSubmit={submit} role="search">
      <label>料理名
        <input name="q" type="search" maxLength={80} defaultValue={search.q} placeholder="例：生姜" />
      </label>
      <label>カテゴリ
        <select name="category" defaultValue={search.category}>
          <option value="">すべて</option>
          {categories.map(([id, label]) => <option value={id} key={id}>{label}</option>)}
        </select>
      </label>
      <button type="submit">検索</button>
    </form>
    <section className="results" aria-labelledby="result-title">
      <div className="result-heading">
        <h2 id="result-title">レシピ一覧</h2>
        {data && <span role="status">{data.total} 件</span>}
      </div>
      {data ? <>
        {data.items.length === 0 && <p className="message">このページにレシピがありません。</p>}
        <ul className="cards">
          {data.items.map((recipe) => <li key={recipe.id} className={"card " + recipe.category}>
            <a href={routeFor(search, recipe.id)}>
              <RecipeImage recipe={recipe} />
              <div className="card-copy">
                <span className="category">{categoryLabel(recipe.category)}</span>
                <h3>{recipe.title}</h3>
                <span className="minutes">{recipe.minutes} 分</span>
              </div>
            </a>
          </li>)}
        </ul>
        <Pagination search={search} data={data} />
      </> : <RequestStatus error={error} />}
    </section>
  </>;
}

function Pagination({ search, data }: { search: Search; data: Page }) {
  const pages = Math.ceil(data.total / data.pageSize);
  if (pages < 2 && data.page === 1) return null;
  return <nav className="paging" aria-label="検索結果のページ">
    {data.page > 1 && <a href={routeFor({ ...search, page: Math.min(data.page - 1, pages || 1) })}>前のページ</a>}
    <span>{data.page} / {pages || 1}</span>
    {data.page < pages && <a href={routeFor({ ...search, page: data.page + 1 })}>次のページ</a>}
  </nav>;
}

function RecipeDetail({ id, search }: { id: string; search: Search }) {
  const { data, error } = useApi<Detail>("/api/recipes/" + id);
  return <>
    <a className="back" href={routeFor(search)}>← レシピ一覧へ</a>
    {data ? <article className="detail">
      <header>
        <p className="category">{categoryLabel(data.recipe.category)} · {data.recipe.minutes} 分</p>
        <h1>{data.recipe.title}</h1>
      </header>
      <RecipeImage recipe={data.recipe} />
      <div className="detail-columns">
        <section><h2>材料</h2>
          <ul>{data.ingredients.map((line, index) => <li key={index}>{line}</li>)}</ul>
        </section>
        <section><h2>作り方</h2>
          <ol>{data.steps.map((line, index) => <li key={index}>{line}</li>)}</ol>
        </section>
      </div>
    </article> : <RequestStatus error={error} />}
  </>;
}

function App() {
  const [location, setLocation] = useState(window.location.hash);
  const { data: release } = useApi<{ version: string }>("/api/version");
  useEffect(() => {
    function updateRoute() {
      setLocation(window.location.hash);
      window.scrollTo({ top: 0 });
    }
    window.addEventListener("hashchange", updateRoute);
    return () => window.removeEventListener("hashchange", updateRoute);
  }, []);
  const { id, search } = readRoute();
  return <div className="shell">
    <header className="masthead"><a href="#/">Recipe Web Lite</a></header>
    <main key={location}>
      {id ? <RecipeDetail id={id} search={search} /> : <Results search={search} />}
    </main>
    <footer>Recipe Web Lite {release && <span>v{release.version}</span>}</footer>
  </div>;
}

createRoot(document.getElementById("root")!).render(<App />);
