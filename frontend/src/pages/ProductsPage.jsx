import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ApiError, apiRequest } from '../services/api.js'
import { orderErrorMessage } from '../utils/orderDisplay.js'
import ProductArtwork from '../components/ProductArtwork.jsx'

function ProductsPage({ user }) {
  const navigate = useNavigate()
  const [products, setProducts] = useState([])
  const [loading, setLoading] = useState(true)
  const [errorMessage, setErrorMessage] = useState('')
  const [quantities, setQuantities] = useState({})
  const [orderErrors, setOrderErrors] = useState({})
  const [orderingProductId, setOrderingProductId] = useState(null)
  const productLoadStarted = useRef(false)

  useEffect(() => {
    if (productLoadStarted.current) {
      return
    }

    productLoadStarted.current = true

    apiRequest('/api/products')
      .then((response) => {
        if (!Array.isArray(response)) {
          throw new Error('Unexpected products response')
        }

        setProducts(response)
      })
      .catch((error) => {
        setErrorMessage(
          error instanceof ApiError && error.code === 'NETWORK_ERROR'
            ? 'Unable to connect to the Store. Please try again.'
            : 'Unable to load products. Please try again.',
        )
      })
      .finally(() => setLoading(false))
  }, [])

  function updateQuantity(productId, value) {
    setQuantities((current) => ({ ...current, [productId]: value }))
    setOrderErrors((current) => ({ ...current, [productId]: '' }))
  }

  async function placeOrder(event, productId) {
    event.preventDefault()

    if (orderingProductId !== null) {
      return
    }

    const quantity = Number(quantities[productId] ?? 1)
    if (!Number.isInteger(quantity) || quantity < 1) {
      setOrderErrors((current) => ({
        ...current,
        [productId]: 'Enter a positive whole-number quantity.',
      }))
      return
    }

    setOrderingProductId(productId)
    setOrderErrors((current) => ({ ...current, [productId]: '' }))

    try {
      const order = await apiRequest('/api/orders', {
        method: 'POST',
        body: { productId, quantity },
      })
      navigate(`/orders/${order.id}`)
    } catch (error) {
      setOrderErrors((current) => ({
        ...current,
        [productId]: orderErrorMessage(
          error,
          'Unable to place the order. Please try again.',
        ),
      }))
    } finally {
      setOrderingProductId(null)
    }
  }

  return (
    <section className="products-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">THE COLLECTION</p>
          <h1>Products</h1>
          <p className="page-intro">Everyday technology, selected for work and study.</p>
        </div>
      </div>

      {loading && <p role="status">Loading products…</p>}

      {!loading && errorMessage && (
        <p className="error-message" role="alert">
          {errorMessage}
        </p>
      )}

      {!loading && !errorMessage && products.length === 0 && (
        <p>No products are currently available.</p>
      )}

      {!loading && !errorMessage && products.length > 0 && (
        <ul className="product-list">
          {products.map((product, index) => (
            <li className="product-card" key={product.id}>
              <div className={`product-art product-art--${index % 3}`} aria-hidden="true">
                <ProductArtwork productName={product.name} />
                <span className="art-number">{String(index + 1).padStart(2, '0')}</span>
              </div>
              <div className="product-info">
                <div className="product-copy">
                  <h2>{product.name}</h2>
                  <p>{product.description ?? 'No description available.'}</p>
                  <p className="product-price">${Number(product.price).toFixed(2)}</p>
                </div>
                <div className="product-actions">
                  {user ? (
                    <form
                      className="order-form"
                      onSubmit={(event) => placeOrder(event, product.id)}
                    >
                      <label htmlFor={`quantity-${product.id}`}>Quantity</label>
                      <input
                        aria-label={`Quantity for ${product.name}`}
                        disabled={orderingProductId !== null}
                        id={`quantity-${product.id}`}
                        min="1"
                        onChange={(event) => updateQuantity(product.id, event.target.value)}
                        step="1"
                        type="number"
                        value={quantities[product.id] ?? 1}
                      />
                      <button className="primary-button" disabled={orderingProductId !== null} type="submit">
                        {orderingProductId === product.id ? 'Placing order…' : 'Place order'}
                        {orderingProductId !== product.id && <span aria-hidden="true">↗</span>}
                      </button>
                      {orderErrors[product.id] && (
                        <p className="error-message" role="alert">
                          {orderErrors[product.id]}
                        </p>
                      )}
                    </form>
                  ) : (
                    <Link className="primary-button action-link" to="/login">
                      Sign in to order <span aria-hidden="true">↗</span>
                    </Link>
                  )}
                </div>
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export default ProductsPage
