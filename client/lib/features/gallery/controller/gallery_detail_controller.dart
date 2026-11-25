import 'package:flutter/foundation.dart';

import '../../catalog/data/catalog_repository.dart' show CatalogException;
import '../data/gallery_repository.dart';
import '../model/gallery_models.dart';

enum GalleryDetailPhase { loading, ready, failed }

/// 图集详情状态。
class GalleryDetailController extends ChangeNotifier {
  GalleryDetailController({required this.repository, required this.entry});

  final GalleryRepository repository;
  final GalleryEntry entry;

  GalleryDetailPhase _phase = GalleryDetailPhase.loading;
  GalleryDetail? _detail;
  String? _error;
  String? _errorDetail;
  bool _disposed = false;

  GalleryDetailPhase get phase => _phase;
  GalleryDetail? get detail => _detail;
  String? get error => _error;
  String? get errorDetail => _errorDetail;

  Future<void> load() async {
    _phase = GalleryDetailPhase.loading;
    _error = null;
    _errorDetail = null;
    _notify();
    try {
      final detail = await repository.loadDetail(entry.targetUrl);
      if (_disposed) {
        return;
      }
      _detail = detail;
      _phase = GalleryDetailPhase.ready;
    } catch (error) {
      if (_disposed) {
        return;
      }
      _phase = GalleryDetailPhase.failed;
      if (error is CatalogException) {
        _error = error.message;
        _errorDetail = error.detail;
      } else {
        _error = '图集加载失败';
        _errorDetail = error.toString();
      }
    } finally {
      _notify();
    }
  }

  void _notify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
