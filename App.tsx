import React, { useEffect, useState } from 'react';
import { 
  StyleSheet, Text, View, NativeModules, Button, 
  ToastAndroid, FlatList, TouchableOpacity, ActivityIndicator, TextInput, PermissionsAndroid, Platform, Alert, AppState 
} from 'react-native';

const { AppUsage } = NativeModules;

// Uygulama veri tipi
interface AppItem {
  appName: string;
  packageName: string;
}

const App = () => {
  const [apps, setApps] = useState<AppItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [blockedApps, setBlockedApps] = useState<string[]>([]); // Yasakli listesini burada da tutalim
  const [limitMinutes, setLimitMinutes] = useState("15"); // Varsayilan 15 dk
  const [isServiceRunning, setIsServiceRunning] = useState(false); // Servis durumu
  const [searchText, setSearchText] = useState(''); // Arama metni

  // Limiti kaydetmek icin
  const saveLimit = () => {
    const limit = parseInt(limitMinutes);
    if (isNaN(limit)) {
      ToastAndroid.show("Lütfen geçerli bir sayı girin", ToastAndroid.SHORT);
      return;
    }
    // Java tarafina milisaniye cinsinden gonderelim (dk * 60 * 1000)
    AppUsage.saveTimeLimit(limit * 60 * 1000); 
    ToastAndroid.show(`Limit ${limit} dk olarak ayarlandı ✅`, ToastAndroid.SHORT);
  };

  // --- YENİ FONKSİYON: BİLDİRİM İZNİ İSTE ---
  const requestNotificationPermission = async () => {
    if (Platform.OS === 'android' && Platform.Version >= 33) {
      try {
        const granted = await PermissionsAndroid.request(
          PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS
        );
        if (granted === PermissionsAndroid.RESULTS.GRANTED) {
          console.log("Bildirim izni verildi");
        } else {
          console.log("Bildirim izni reddedildi");
          ToastAndroid.show("Bildirim izni verilmediği için servis bildirimi görünmeyebilir.", ToastAndroid.LONG);
        }
      } catch (err) {
        console.warn(err);
      }
    }
  };

  // --- IZIN KONTROL MEKANIZMASI ---
  const checkPermissions = async () => {
    
    // 1. OVERLAY (Kilit Ekrani) IZNI KONTROLU
    const hasOverlay = await AppUsage.hasOverlayPermission();
    if (!hasOverlay) {
      Alert.alert(
        "Gerekli İzin: Üstte Gösterme",
        "Uygulamaları kilitleyebilmek için 'Diğer uygulamaların üzerinde göster' iznini vermelisiniz.",
        [
          { text: "Vazgeç", style: "cancel" },
          { text: "Ayarları Aç", onPress: () => AppUsage.openOverlaySettings() }
        ]
      );
      return; // Kullanici izni verip donene kadar dur
    }

    // 2. USAGE (Kullanim Takibi) IZNI KONTROLU
    const hasUsage = await AppUsage.hasUsagePermission();
    if (!hasUsage) {
      Alert.alert(
        "Gerekli İzin: Kullanım Erişimi",
        "Hangi uygulamada olduğunuzu görebilmek için 'Kullanım Erişimi' iznini vermelisiniz.",
        [
          { text: "Vazgeç", style: "cancel" },
          { text: "Ayarları Aç", onPress: () => AppUsage.openUsageSettings() }
        ]
      );
      return;
    }

    // 3. BILDIRIM IZNI (Android 13+)
    await requestNotificationPermission();
  };

  // Uygulama ilk acildiginda ve her on plana geldiginde (Ayarlardan donunce) kontrol et
  useEffect(() => {
    checkPermissions();

    // Kullanici ayarlara gidip geri dondugunde tekrar kontrol etmek icin Listener ekliyoruz
    const subscription = AppState.addEventListener("change", nextAppState => {
      if (nextAppState === "active") {
        checkPermissions();
      }
    });

    return () => {
      subscription.remove();
    };
  }, []);

  // --- YENİ FONKSİYON: KOTAYI SIFIRLA (TEST İÇİN) ---

  const resetUsage = () => {
    AppUsage.resetUsageStats();
    ToastAndroid.show("Sayaç sıfırlandı! Limit tekrar başladı.", ToastAndroid.SHORT);
  };

  // Uygulamalari Java'dan Cek
  const loadApps = async () => {
    setLoading(true);
    try {
      const installedApps = await AppUsage.getInstalledApps();
      // Isme gore sirala (A-Z)
      installedApps.sort((a: AppItem, b: AppItem) => a.appName.localeCompare(b.appName));
      setApps(installedApps);
    } catch (e) {
      console.error(e);
      ToastAndroid.show("Uygulama listesi alınamadı", ToastAndroid.SHORT);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadApps();
  }, []);

  // Bir uygulamaya tiklaninca yasakla/yasagi kaldir
  const toggleBlock = (packageName: string, appName: string) => {
    let newBlockedList = [...blockedApps];
    
    if (newBlockedList.includes(packageName)) {
      // Zaten yasakliysa cikar
      newBlockedList = newBlockedList.filter(pkg => pkg !== packageName);
      ToastAndroid.show(`${appName} yasağı kalktı`, ToastAndroid.SHORT);
    } else {
      // Yasakli degilse ekle
      newBlockedList.push(packageName);
      ToastAndroid.show(`${appName} yasaklandı! 🚫`, ToastAndroid.SHORT);
    }

    setBlockedApps(newBlockedList);
    // Java tarafina guncel listeyi gonder
    AppUsage.setBlockedApps(newBlockedList);
  };

  const startService = async () => {
    AppUsage.startMonitoringService();
    setIsServiceRunning(true);
    ToastAndroid.show("Servis Başlatıldı! 🚀", ToastAndroid.SHORT);
  };

  const stopService = () => {
    AppUsage.stopMonitoringService();
    setIsServiceRunning(false);
    ToastAndroid.show("Servis Durduruldu 🛑", ToastAndroid.SHORT);
  };

  const renderAppItem = ({ item }: { item: AppItem }) => {
    const isBlocked = blockedApps.includes(item.packageName);
    return (
      <TouchableOpacity 
        style={[styles.item, isBlocked && styles.itemBlocked]} 
        onPress={() => toggleBlock(item.packageName, item.appName)}
      >
        <Text style={[styles.appName, isBlocked && styles.textBlocked]}>
          {item.appName}
        </Text>
        <Text style={styles.pkgName}>{item.packageName}</Text>
        {isBlocked && <Text style={styles.blockedBadge}>YASAKLI</Text>}
      </TouchableOpacity>
    );
  };

  const filteredApps = apps.filter(app => app.appName.toLowerCase().includes(searchText.toLowerCase()));

  return (
    <View style={styles.container}>
      <View style={styles.header}>
        <Text style={styles.title}>Odağını Koru</Text>
        <View style={styles.controls}>
          {isServiceRunning ? <Button title="Durdur" color="red" onPress={stopService} /> : <Button title="Başlat" color="green" onPress={startService} />}
          <View style={{width: 10}} />
          
        </View>
      </View>

      {/* --- YENİ KISIM: LİMİT AYARI --- */}
      <View style={styles.limitContainer}>
        <Text style={styles.label}>Günlük Limit (Dakika):</Text>
        <View style={{flexDirection: 'row', alignItems: 'center'}}>
          <TextInput 
            style={styles.input} 
            value={limitMinutes}
            onChangeText={setLimitMinutes}
            keyboardType="numeric"
          />
          <Button title="Kaydet" onPress={saveLimit} />
          <View style={{width: 10}} />
          <Button title="Kotayı Sıfırla (Test)" color="orange" onPress={resetUsage} />
        </View>
      </View>
      <View style={styles.divider} />
      {/* ------------------------------- */}

      <Text style={styles.subTitle}>Engellenecek Uygulamaları Seç:</Text>

      {/* Arama Kutusu ve Yenile Butonu */}
      <View style={{flexDirection: 'row', alignItems: 'center', marginBottom: 10, justifyContent: 'center'}}>
        <TextInput
          style={[styles.searchInput, {flex: 1}]}
          placeholder="Uygulama ara..."
          value={searchText}
          onChangeText={setSearchText}
        />
        <View style={{width: 10}} />
        <View style={{height: 40, justifyContent: 'center'}}>
          <Button title="Yenile" onPress={loadApps} />
        </View>
      </View>

      {loading ? (
        <ActivityIndicator size="large" color="blue" style={{marginTop: 50}} />
      ) : (
        <FlatList
          data={filteredApps}
          keyExtractor={(item) => item.packageName}
          renderItem={renderAppItem}
          contentContainerStyle={{paddingBottom: 20}}
        />
      )}
    </View>
  );
};

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: '#f5f5f5', paddingTop: 50, paddingHorizontal: 20 },
  header: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 20 },
  title: { fontSize: 24, fontWeight: 'bold', color: '#333' },
  controls: { flexDirection: 'row' },
  subTitle: { fontSize: 16, marginBottom: 10, color: '#666' },

  limitContainer: { marginVertical: 15 },
  label: { fontSize: 16, marginBottom: 5, color: '#333' },
  input: { 
    borderWidth: 1, borderColor: '#ccc', borderRadius: 5, 
    padding: 10, width: 80, marginRight: 10, backgroundColor: 'white',
    textAlign: 'center', fontSize: 18
  },
  divider: { height: 1, backgroundColor: '#ddd', marginVertical: 10 },
  
  item: { 
    backgroundColor: 'white', 
    padding: 15, 
    borderRadius: 10, 
    marginBottom: 10,
    elevation: 2, // Android golge efekti
    borderWidth: 1,
    borderColor: 'transparent'
  },
  itemBlocked: {
    backgroundColor: '#ffebee', // Acik kirmizi arka plan
    borderColor: 'red'
  },
  appName: { fontSize: 18, fontWeight: 'bold', color: '#333' },
  textBlocked: { color: '#d32f2f' },
  pkgName: { fontSize: 12, color: '#999' },
  blockedBadge: { 
    position: 'absolute', right: 15, top: 15, 
    color: 'red', fontWeight: 'bold', fontSize: 12 
  },
  searchInput: {
    borderWidth: 1,
    borderColor: '#ccc',
    borderRadius: 5,
    padding: 10,
    backgroundColor: 'white',
    fontSize: 16,
    height: 40
  }
});

export default App;