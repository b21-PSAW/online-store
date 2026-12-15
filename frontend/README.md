# Frontend

React + Vite frontend for the COMP5348 online store.

## Current Features

- Browse products and place an order for a selected quantity after signing in.
- Sign in, restore an existing session, and sign out.
- View your orders and their payment and delivery status.
- Cancel an order when the Store reports that it is still cancellable.

## Prerequisites

- Node.js 22.22.2+, 24.15.0+, or 26+
- npm

## Install

From the repository root:

```bash
npm --prefix frontend install
```

## Development

```bash
npm --prefix frontend run dev
```

The frontend defaults to `http://localhost:5173`. Vite uses this port strictly
and reports an error if it is unavailable. To use another port, copy
`.env.example` to `.env.local` and set `FRONTEND_PORT` to a free TCP port.

### Store API proxy

During development, Vite forwards relative `/api/...` requests to the Store
backend. Store runs on `http://localhost:8084` by default, as configured by its
`STORE_PORT` setting, and must be running for real API calls to succeed.

Set the server-side `STORE_API_URL` value in `.env.local` if the Store is
available at another URL. This value configures only the Vite proxy and is not
exposed to browser code.

Store's trusted origins must include the frontend's browser origin:
`http://localhost:5173` by default, or the matching origin when
`FRONTEND_PORT` is changed. See the root README for starting the backend and
the seeded demo account.

## Lint

```bash
npm --prefix frontend run lint
```

## Test

```bash
npm --prefix frontend run test -- --run
```

## Build

```bash
npm --prefix frontend run build
```

The production bundle is written to `frontend/dist/`.
