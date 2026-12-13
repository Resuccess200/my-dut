import { formBindingData, FormExtensionAbility, formInfo } from '@kit.FormKit';
import { Want } from '@kit.AbilityKit';
import { KvStore } from '../utils/KvStore';
import { WidgetUpdater } from './WidgetUpdater';

export default class EntryFormAbility extends FormExtensionAbility {
  onAddForm(want: Want): formBindingData.FormBindingData {
    KvStore.init(this.context);
    const params = want.parameters;
    const formId = params ? String(params[formInfo.FormParam.IDENTITY_KEY] ?? '') : '';
    const formName = params ? String(params[formInfo.FormParam.NAME_KEY] ?? 'schedule_overview') : 'schedule_overview';
    const rawDim = params ? Number(params[formInfo.FormParam.DIMENSION_KEY] ?? 3) : 3;
    const dim = Number.isNaN(rawDim) || rawDim <= 0 ? 3 : rawDim;
    if (formId.length > 0) {
      WidgetUpdater.registerForm(formName, formId, dim);
    }
    if (formName === 'card_balance') {
      return formBindingData.createFormBindingData(WidgetUpdater.buildCardData(true));
    }
    if (formId.length > 0) {
      WidgetUpdater.scheduleNextRefresh(formId, true);
    }
    return formBindingData.createFormBindingData(WidgetUpdater.buildScheduleData(dim, true));
  }

  onUpdateForm(formId: string): void {
    KvStore.init(this.context);
    WidgetUpdater.updateById(formId, true);
  }

  onFormEvent(formId: string, _message: string): void {
    KvStore.init(this.context);
    WidgetUpdater.updateById(formId, true);
  }

  onRemoveForm(formId: string): void {
    KvStore.init(this.context);
    WidgetUpdater.unregisterForm(formId);
  }

  onAcquireFormState(_want: Want): formInfo.FormState {
    return formInfo.FormState.READY;
  }
}
