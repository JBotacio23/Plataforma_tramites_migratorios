// Inicializa Vercel Speed Insights para medir rendimiento en produccion.
// No recolecta datos en modo desarrollo.
import { injectSpeedInsights } from '@vercel/speed-insights';

/**
 * Inicializa Speed Insights.
 * Solo recolecta metricas en produccion (NODE_ENV=production).
 */
export function iniciarSpeedInsights() {
  injectSpeedInsights();
}
