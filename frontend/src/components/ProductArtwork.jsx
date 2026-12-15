const PRODUCT_ART_TYPES = new Map([
  ['mechanical keyboard', 'keyboard'],
  ['wireless mouse', 'mouse'],
  ['27-inch monitor', 'monitor'],
])

function ProductArtwork({ productName }) {
  const type = PRODUCT_ART_TYPES.get(productName.trim().toLowerCase()) ?? 'generic'

  if (type === 'keyboard') {
    return (
      <svg viewBox="0 0 220 110" fill="none" aria-hidden="true">
        <g transform="rotate(-7 110 55)">
          <rect x="13" y="18" width="194" height="75" rx="9" fill="#383d40" />
          {Array.from({ length: 5 }, (_, row) =>
            Array.from({ length: 11 }, (_, column) => (
              <rect
                key={`${row}-${column}`}
                x={25 + column * 15.8}
                y={27 + row * 12}
                width="12.4"
                height="8.6"
                rx="2"
                fill={(column + row) % 7 === 0 ? '#cde89c' : '#d9dddb'}
              />
            )),
          )}
        </g>
      </svg>
    )
  }

  if (type === 'mouse') {
    return (
      <svg viewBox="0 0 220 130" fill="none" aria-hidden="true">
        <ellipse cx="110" cy="107" rx="53" ry="10" fill="#c4caba" />
        <path
          d="M110 14C76 14 65 45 65 72V83C65 111 85 121 110 121S155 111 155 83V72C155 45 143 14 110 14Z"
          fill="#343b39"
        />
        <path d="M110 14V55" stroke="#8c9390" strokeWidth="2" />
        <rect x="107" y="32" width="6" height="15" rx="3" fill="#bbd38b" />
      </svg>
    )
  }

  if (type === 'monitor') {
    return (
      <svg viewBox="0 0 220 135" fill="none" aria-hidden="true">
        <rect x="18" y="8" width="184" height="104" rx="7" fill="#32383d" />
        <rect x="24" y="14" width="172" height="92" rx="2" fill="#879da2" />
        <path d="M24 83 90 44 144 88 196 28V106H24Z" fill="#b4c2ba" />
        <path d="M24 106 95 72 143 91 196 53V106Z" fill="#5b777c" />
        <path
          d="M110 112V125M88 127H132"
          stroke="#3a4044"
          strokeWidth="7"
          strokeLinecap="round"
        />
      </svg>
    )
  }

  return (
    <svg viewBox="0 0 220 135" fill="none" aria-hidden="true">
      <rect x="48" y="26" width="124" height="84" rx="18" fill="#d7dad3" />
      <circle cx="85" cy="68" r="17" fill="#b5bab0" />
      <path d="m64 101 35-29 24 20 18-15 31 26v7H48Z" fill="#858c82" />
      <path d="M82 119h56" stroke="#3f4541" strokeWidth="7" strokeLinecap="round" />
    </svg>
  )
}

export default ProductArtwork
