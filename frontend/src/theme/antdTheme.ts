import type { ConfigProviderProps } from 'ant-design-vue'

/**
 * antd 主题映射（PLATE 设计系统）
 * 说明：antd 主题必须是 JS 字面量，无法直接消费 CSS 变量，
 * 因此此处颜色与 src/styles/tokens.css 保持同步——改色时两处一起改。
 */
export const nexusTheme: NonNullable<ConfigProviderProps['theme']> = {
  token: {
    colorPrimary: '#c0392b',
    colorInfo: '#c0392b',
    colorLink: '#c0392b',
    colorLinkHover: '#8e2a1e',
    colorSuccess: '#2f7d4f',
    colorWarning: '#b4761f',
    colorError: '#c0392b',
    colorText: '#17140e',
    colorTextSecondary: '#5d5648',
    colorTextTertiary: '#938b79',
    colorBgBase: '#efebe3',
    colorBgContainer: '#f7f4ec',
    colorBgElevated: '#f7f4ec',
    colorBorder: 'rgba(23, 20, 14, 0.2)',
    colorBorderSecondary: 'rgba(23, 20, 14, 0.1)',
    borderRadius: 8,
    borderRadiusLG: 12,
    borderRadiusSM: 6,
    fontFamily: "'Noto Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif",
    fontSize: 14,
    controlHeight: 34,
    controlHeightLG: 40,
  },
}
