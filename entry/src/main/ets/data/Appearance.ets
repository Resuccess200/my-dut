import { ConfigurationConstant } from '@kit.AbilityKit';
import { fileIo } from '@kit.CoreFileKit';
import { KvStore } from '../utils/KvStore';

export const KEY_STORAGE_APPEARANCE_REV = 'idut_appearance_rev';
export const KEY_STORAGE_IS_DARK = 'idut_is_dark';

export enum ThemeMode {
  SYSTEM = 'SYSTEM',
  LIGHT = 'LIGHT',
  DARK = 'DARK'
}

export enum BackgroundStyle {
  NONE = 'NONE',
  PATTERN = 'PATTERN',
  IMAGE = 'IMAGE'
}

export enum PatternStyle {
  MAGNOLIA = 'MAGNOLIA',
  DUT = 'DUT'
}

export interface AccentPreset {
  id: string;
  label: string;
  rgb: number;
}

export const ACCENT_PRESETS: AccentPreset[] = [
  { id: 'DUT_BLUE', label: '大工蓝', rgb: 0x0056A6 },
  { id: 'TEAL', label: '青', rgb: 0x00695C },
  { id: 'GREEN', label: '绿', rgb: 0x2E7D32 },
  { id: 'PURPLE', label: '紫', rgb: 0x6750A4 },
  { id: 'ORANGE', label: '橙', rgb: 0xA85B00 },
  { id: 'ROSE', label: '玫红', rgb: 0xB3265B },
  { id: 'CUSTOM', label: '自定义', rgb: 0x0056A6 }
];

export class AppearanceConfig {
  mode: ThemeMode = ThemeMode.SYSTEM;
  accentId: string = 'DUT_BLUE';
  style: BackgroundStyle = BackgroundStyle.NONE;
  pattern: PatternStyle = PatternStyle.MAGNOLIA;
  customAccent: number = 0x0056A6;
  imagePath: string | null = null;
  opacity: number = 26;
  imageScale: number = 1.0;
  blurRadius: number = 0;
  imageOffsetX: number = 0.0;
  imageOffsetY: number = 0.0;

  clone(): AppearanceConfig {
    const c = new AppearanceConfig();
    c.mode = this.mode;
    c.accentId = this.accentId;
    c.style = this.style;
    c.pattern = this.pattern;
    c.customAccent = this.customAccent;
    c.imagePath = this.imagePath;
    c.opacity = this.opacity;
    c.imageScale = this.imageScale;
    c.blurRadius = this.blurRadius;
    c.imageOffsetX = this.imageOffsetX;
    c.imageOffsetY = this.imageOffsetY;
    return c;
  }

  seedRgb(): number {
    if (this.accentId === 'CUSTOM') {
      return this.customAccent & 0xFFFFFF;
    }
    for (let i = 0; i < ACCENT_PRESETS.length; i++) {
      if (ACCENT_PRESETS[i].id === this.accentId) {
        return ACCENT_PRESETS[i].rgb;
      }
    }
    return 0x0056A6;
  }
}

export class ThemePalette {
  dark: boolean = false;
  background: string = '#FBF8FD';
  surface: string = '#FBF8FD';
  surfaceCard: string = '#EEF0F7';
  surfaceCardSoft: string = '#F3F4F9';
  onSurface: string = '#191C20';
  onSurfaceVariant: string = '#5A5F66';
  outline: string = '#D5D8E0';
  primary: string = '#0056A6';
  onPrimary: string = '#FFFFFF';
  primaryContainer: string = '#D6E3FF';
  onPrimaryContainer: string = '#001B3E';
  secondaryContainer: string = '#DDE3F0';
  onSecondaryContainer: string = '#181C23';
  error: string = '#BA1A1A';
  errorContainer: string = '#FFDAD6';
  onErrorContainer: string = '#410002';
  successBg: string = '#E7F4E8';
  successFg: string = '#2E7D32';
}

function clamp255(n: number): number {
  return Math.max(0, Math.min(255, Math.round(n)));
}

function lerpRgb(a: number, b: number, t: number): number {
  const r = ((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t;
  const g = ((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t;
  const bl = (a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t;
  return (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(bl);
}

export function rgbToHex(rgb: number): string {
  const clean = (rgb & 0xFFFFFF).toString(16).toUpperCase().padStart(6, '0');
  return `#${clean}`;
}

export function rgbWithAlpha(rgb: number, alpha01: number): string {
  const a = clamp255(alpha01 * 255).toString(16).toUpperCase().padStart(2, '0');
  const clean = (rgb & 0xFFFFFF).toString(16).toUpperCase().padStart(6, '0');
  return `#${a}${clean}`;
}

function inkOn(rgb: number): string {
  const r = ((rgb >> 16) & 0xFF) / 255.0;
  const g = ((rgb >> 8) & 0xFF) / 255.0;
  const b = (rgb & 0xFF) / 255.0;
  const lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
  return lum > 0.55 ? '#14161A' : '#FFFFFF';
}

export function computePalette(config: AppearanceConfig, systemDark: boolean): ThemePalette {
  const dark = config.mode === ThemeMode.DARK || (config.mode === ThemeMode.SYSTEM && systemDark);
  const seed = config.seedRgb();
  const baseBg = dark ? 0x121316 : 0xFBF8FD;
  const baseVar = dark ? 0x44474E : 0xE0E2EC;
  const p = new ThemePalette();
  p.dark = dark;
  p.background = rgbToHex(baseBg);
  p.surface = rgbToHex(baseBg);
  p.surfaceCard = rgbWithAlpha(lerpRgb(baseVar, seed, dark ? 0.16 : 0.10), dark ? 0.42 : 0.40);
  p.surfaceCardSoft = rgbWithAlpha(lerpRgb(baseVar, seed, dark ? 0.12 : 0.08), dark ? 0.28 : 0.26);
  p.onSurface = dark ? '#E2E2E6' : '#191C20';
  p.onSurfaceVariant = dark ? '#A8ADB5' : '#5A5F66';
  p.outline = dark ? '#3B3E46' : '#D5D8E2';
  const primaryRgb = dark ? lerpRgb(seed, 0xFFFFFF, 0.38) : seed;
  const containerRgb = dark ? lerpRgb(seed, 0x000000, 0.45) : lerpRgb(seed, 0xFFFFFF, 0.80);
  const secRgb = dark ? lerpRgb(seed, 0x000000, 0.52) : lerpRgb(seed, 0xFFFFFF, 0.82);
  p.primary = rgbToHex(primaryRgb);
  p.onPrimary = inkOn(primaryRgb);
  p.primaryContainer = rgbToHex(containerRgb);
  p.onPrimaryContainer = inkOn(containerRgb);
  p.secondaryContainer = rgbToHex(secRgb);
  p.onSecondaryContainer = inkOn(secRgb);
  p.error = dark ? '#FFB4AB' : '#BA1A1A';
  p.errorContainer = dark ? '#93000A' : '#FFDAD6';
  p.onErrorContainer = dark ? '#FFDAD6' : '#410002';
  p.successBg = dark ? '#1B3323' : '#E7F4E8';
  p.successFg = dark ? '#8BD99A' : '#2E7D32';
  return p;
}

const PREFS = 'appearance';

export class AppearanceStore {
  private static cached: AppearanceConfig | null = null;

  static current(): AppearanceConfig {
    if (AppearanceStore.cached) {
      return AppearanceStore.cached.clone();
    }
    const c = new AppearanceConfig();
    const m = KvStore.getString(PREFS, 'theme_mode', ThemeMode.SYSTEM);
    c.mode = m === ThemeMode.LIGHT ? ThemeMode.LIGHT : (m === ThemeMode.DARK ? ThemeMode.DARK : ThemeMode.SYSTEM);
    const acc = KvStore.getString(PREFS, 'accent', 'DUT_BLUE');
    c.accentId = acc === 'WALLPAPER' ? 'DUT_BLUE' : acc;
    const st = KvStore.getString(PREFS, 'bg_style', BackgroundStyle.NONE);
    c.style = st === BackgroundStyle.PATTERN ? BackgroundStyle.PATTERN
      : (st === BackgroundStyle.IMAGE ? BackgroundStyle.IMAGE : BackgroundStyle.NONE);
    const pat = KvStore.getString(PREFS, 'bg_pattern', PatternStyle.MAGNOLIA);
    c.pattern = pat === PatternStyle.DUT ? PatternStyle.DUT : PatternStyle.MAGNOLIA;
    c.customAccent = KvStore.getNumber(PREFS, 'accent_custom', 0x0056A6) & 0xFFFFFF;
    const imgPath = KvStore.getOptString(PREFS, 'bg_image');
    if (imgPath) {
      try {
        c.imagePath = fileIo.accessSync(imgPath) ? imgPath : null;
      } catch (_e) {
        c.imagePath = null;
      }
    }
    c.opacity = Math.max(0, Math.min(100, KvStore.getNumber(PREFS, 'bg_opacity', 26)));
    c.imageScale = Math.max(0.3, Math.min(3.0, KvStore.getNumber(PREFS, 'bg_scale', 1.0)));
    c.blurRadius = Math.max(0, Math.min(30, KvStore.getNumber(PREFS, 'bg_blur_radius', 0)));
    c.imageOffsetX = Math.max(-3.0, Math.min(3.0, KvStore.getNumber(PREFS, 'bg_offset_x', 0.0)));
    c.imageOffsetY = Math.max(-3.0, Math.min(3.0, KvStore.getNumber(PREFS, 'bg_offset_y', 0.0)));
    AppearanceStore.cached = c;
    return c.clone();
  }

  static palette(): ThemePalette {
    const sysDark = AppStorage.get<boolean>(KEY_STORAGE_IS_DARK) ?? false;
    return computePalette(AppearanceStore.current(), sysDark);
  }

  static save(next: AppearanceConfig): void {
    const c = next.clone();
    c.opacity = Math.max(0, Math.min(100, Math.round(c.opacity)));
    c.imageScale = Math.max(0.3, Math.min(3.0, c.imageScale));
    c.blurRadius = Math.max(0, Math.min(30, Math.round(c.blurRadius)));
    c.imageOffsetX = Math.max(-3.0, Math.min(3.0, c.imageOffsetX));
    c.imageOffsetY = Math.max(-3.0, Math.min(3.0, c.imageOffsetY));
    AppearanceStore.cached = c;
    KvStore.setString(PREFS, 'theme_mode', c.mode);
    KvStore.setString(PREFS, 'accent', c.accentId);
    KvStore.setString(PREFS, 'bg_style', c.style);
    KvStore.setString(PREFS, 'bg_pattern', c.pattern);
    KvStore.setNumber(PREFS, 'accent_custom', c.customAccent);
    KvStore.setString(PREFS, 'bg_image', c.imagePath);
    KvStore.setNumber(PREFS, 'bg_opacity', c.opacity);
    KvStore.setNumber(PREFS, 'bg_scale', c.imageScale);
    KvStore.setNumber(PREFS, 'bg_blur_radius', c.blurRadius);
    KvStore.setNumber(PREFS, 'bg_offset_x', c.imageOffsetX);
    KvStore.setNumber(PREFS, 'bg_offset_y', c.imageOffsetY);
    AppearanceStore.applyColorMode(c.mode);
    const rev = AppStorage.get<number>(KEY_STORAGE_APPEARANCE_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_APPEARANCE_REV, rev + 1);
  }

  static applyColorMode(mode: ThemeMode): void {
    const ctx = KvStore.context();
    if (!ctx) {
      return;
    }
    try {
      const target = mode === ThemeMode.LIGHT
        ? ConfigurationConstant.ColorMode.COLOR_MODE_LIGHT
        : (mode === ThemeMode.DARK
          ? ConfigurationConstant.ColorMode.COLOR_MODE_DARK
          : ConfigurationConstant.ColorMode.COLOR_MODE_NOT_SET);
      ctx.getApplicationContext().setColorMode(target);
    } catch (_e) {
      // ignore
    }
  }

  static copyPickedImage(sourceUri: string): string | null {
    const root = KvStore.filesDir();
    if (root.length === 0) {
      return null;
    }
    const dir = `${root}/appearance`;
    try {
      if (!fileIo.accessSync(dir)) {
        fileIo.mkdirSync(dir);
      }
      const existing = fileIo.listFileSync(dir);
      for (let i = 0; i < existing.length; i++) {
        if (existing[i].startsWith('background')) {
          try {
            fileIo.unlinkSync(`${dir}/${existing[i]}`);
          } catch (_e) {
            // ignore
          }
        }
      }
      const dest = `${dir}/background_${Date.now()}.jpg`;
      const srcFile = fileIo.openSync(sourceUri, fileIo.OpenMode.READ_ONLY);
      const dstFile = fileIo.openSync(dest, fileIo.OpenMode.CREATE | fileIo.OpenMode.TRUNC | fileIo.OpenMode.WRITE_ONLY);
      fileIo.copyFileSync(srcFile.fd, dstFile.fd);
      fileIo.closeSync(srcFile.fd);
      fileIo.closeSync(dstFile.fd);
      return dest;
    } catch (_e) {
      return null;
    }
  }

  static clearBackgroundImages(): void {
    const root = KvStore.filesDir();
    if (root.length === 0) {
      return;
    }
    const dir = `${root}/appearance`;
    try {
      if (fileIo.accessSync(dir)) {
        const list = fileIo.listFileSync(dir);
        for (let i = 0; i < list.length; i++) {
          try {
            fileIo.unlinkSync(`${dir}/${list[i]}`);
          } catch (_e) {
            // ignore
          }
        }
      }
    } catch (_e) {
      // ignore
    }
  }
}
