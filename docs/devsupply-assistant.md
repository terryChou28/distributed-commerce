# DevSupply — optional AI shopping assistant

The store runs as before with AI disabled. It uses local, self-hosted Llama 3.2 3B via Ollama; no API key or paid AI service is required.

1. Install Ollama on the host and run `ollama pull llama3.2:3b`.
2. Confirm the host API: `Invoke-RestMethod http://localhost:11434/api/tags` (PowerShell).
3. Set `AI_ENABLED=true` in the existing root `.env` (do not regenerate database or JWT secrets).
4. Run `docker compose up --build -d`. The API uses `http://host.docker.internal:11434` for Ollama by default on Docker Desktop.
5. Open http://localhost:3000, sign in, and ask “keyboard under $100”.

The assistant uses bounded keyword retrieval against in-stock database products, optional **per-item** budget filtering, and a local model to generate a short explanation and product IDs. The server checks those IDs against the candidate set; product cards use database values, not model-supplied prices. AI cannot place orders, edit inventory, or access customer data. Questions are limited to 500 characters and one generation per backend instance. This is a small-catalog RAG demo, not vector search or an autonomous agent. Generated explanations can still be imperfect.

The default Compose stack binds the web and API ports to loopback and AI is off by default. Do not expose the Ollama API publicly; the local server does not require an API key. If the Docker API cannot reach Ollama, confirm Docker Desktop host networking before changing host bindings. The cloud Compose example intentionally leaves AI off.

Run the focused tests in `backend`:

```sh
mvn -B -ntp -Dtest=CommerceOrderTest,CommerceApiTest,CommerceCatalogTest,CommerceChatTest clean test
```

Product illustrations are original AI-generated demo photography, not vendor photos. Prices and stock are fictional demonstration data. The new catalog migration appends items without changing existing inventory or orders. Disable the assistant with `AI_ENABLED=false`.
