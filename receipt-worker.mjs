export default {
  async fetch(request, env) {
    if (!env.CLIENT_SECRET || !env.RECEIPT_TOKEN ||
        request.headers.get("Authorization") !== "Bearer " + env.CLIENT_SECRET)
      return new Response(null, {status: 403})
    if (request.method !== "POST") return new Response(null, {status: 405})
    const {qr} = await request.json().catch(() => null) || {}
    if (typeof qr !== "string" || qr.length > 256 || !/^t=\d{8}T\d{4,6}&s=\d+(?:\.\d{1,2})?&fn=\d+&i=\d+&fp=\d+&n=1$/.test(qr))
      return new Response(null, {status: 400})
    try {
      const body = new FormData()
      body.set("token", env.RECEIPT_TOKEN)
      body.set("qrraw", qr)
      const upstream = await fetch("https://proverkacheka.com/api/v1/check/get", {
        method: "POST", body, redirect: "error", signal: AbortSignal.timeout(24000)
      })
      const data = await upstream.json()
      const receipt = data.data?.json
      if (!upstream.ok || data.code !== 1 || !receipt?.items?.length) throw Error()
      const items = receipt.items.map(({name, quantity, price, sum}) => ({name, quantity, price, sum}))
      return Response.json({totalSum: receipt.totalSum, items}, {headers: {"Cache-Control":"no-store"}})
    } catch {
      return new Response(null, {status: 502})
    }
  }
}
